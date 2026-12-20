"use strict";

const REFRESH_MS = 2000;

const $ = (id) => document.getElementById(id);

let token = sessionStorage.getItem("token");
let selectedRide = null; // ride id whose history fills the activity panel
let latest = null;
let session = 0; // goes up on sign-in and sign-out, so that late responses can be ignored
let timer = null;

// ---------- API ----------

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function api(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { signal: AbortSignal.timeout(10000), ...options });
  } catch {
    throw new ApiError(0, `Can't reach ${location.origin}`);
  }
  if (!response.ok) throw new ApiError(response.status, `The server answered with an error (${response.status})`);
  return response.json();
}

const adminApi = (path) =>
  api(`/api/admin/${path}`, { headers: { Authorization: `Bearer ${token}` } });

// ---------- Rendering ----------

/** Text is always added as text, never as HTML, because usernames come from users. */
function el(tag, className, ...children) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  node.append(...children.map((child) => child ?? "–"));
  return node;
}

const STATUS_STYLE = {
  ONLINE: "good", COMPLETED: "good", BUSY: "active", MATCHED: "active", ACCEPTED: "active",
  PENDING: "waiting", CANCELLED: "bad", PAID: "good", FAILED: "bad", OFFLINE: "muted",
};
const sentence = (value) => value.charAt(0) + value.slice(1).toLowerCase().replaceAll("_", " ");
const badge = (status) => el("span", `badge ${STATUS_STYLE[status] || "muted"}`, sentence(status));
const place = (lon, lat) => (lon == null ? null : `${lat.toFixed(4)}, ${lon.toFixed(4)}`);

/** The status of the charge, with the reason on hover if it was declined. */
function payment(ride) {
  if (!ride.paymentStatus) return null;
  const status = badge(ride.paymentStatus);
  if (ride.paymentFailureReason) status.title = sentence(ride.paymentFailureReason);
  return status;
}

function fare(ride) {
  if (ride.fare == null) return null;
  const amount = el("span", "", ride.fare.toLocaleString(undefined,
    { style: "currency", currency: ride.currency, currencyDisplay: "narrowSymbol" }));
  amount.title = ride.currency;
  return amount;
}

// An online driver who has stopped reporting gets no rides
const lastSeen = (d) => ago(d.lastSeenAt) ?? (d.status === "OFFLINE" ? null : "No signal");

function ago(time) {
  if (!time) return null;
  const seconds = Math.max(0, Math.round((Date.now() - new Date(time)) / 1000));
  if (seconds < 60) return `${seconds}s ago`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ago`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}h ago`;
  return `${Math.floor(seconds / 86400)}d ago`;
}

function rideButton(id) {
  if (id == null) return null;
  const button = el("button", "link", `#${id}`);
  button.type = "button";
  button.dataset.ride = id;
  button.title = `Show the history of ride ${id}`;
  return button;
}

function row(...cells) {
  return el("tr", "", ...cells.map((cell) => el("td", typeof cell === "number" ? "number" : "", cell)));
}

function fill(id, nodes, emptyText) {
  const target = $(id);
  if (!nodes.length) {
    const columns = target.closest("table")?.querySelectorAll("th").length;
    const cell = el(columns ? "td" : "li", "empty", emptyText);
    if (columns) cell.colSpan = columns;
    nodes = [columns ? el("tr", "", cell) : cell];
  }
  // Replacing a focused button would drop keyboard focus on every refresh
  const focusedRide = target.contains(document.activeElement) && document.activeElement.dataset.ride;
  target.replaceChildren(...nodes);
  if (focusedRide) target.querySelector(`[data-ride="${focusedRide}"]`)?.focus({ preventScroll: true });
}

const ACTIVITY = {
  USER_REGISTERED: (a) => (a.driver ? `${a.driver} signed up as a driver` : `${a.rider} signed up as a rider`),
  RIDE_REQUESTED: (a) => `${a.rider} requested a ride`,
  DRIVER_MATCHED: (a) => `Offered to ${a.driver}`,
  DRIVER_DECLINED: (a) => `${a.driver} declined`,
  DRIVER_UNAVAILABLE: (a) => `${a.driver} was no longer available`,
  RIDE_ACCEPTED: (a) => `${a.driver} accepted`,
  RIDE_COMPLETED: (a) => `${a.driver} completed the ride`,
  RIDE_CANCELLED: (a) => `${a.rider} cancelled`,
  RIDE_EXPIRED: () => "Cancelled because no driver was found",
};
const ACTIVITY_STYLE = {
  RIDE_REQUESTED: "waiting", DRIVER_MATCHED: "active", RIDE_ACCEPTED: "active", RIDE_COMPLETED: "good",
  DRIVER_DECLINED: "bad", DRIVER_UNAVAILABLE: "bad", RIDE_CANCELLED: "bad", RIDE_EXPIRED: "bad",
};

function renderActivity(events) {
  $("activity-title").textContent = selectedRide ? `Activity for ride #${selectedRide}` : "Activity";
  $("all-activity").hidden = !selectedRide;
  fill("activity", events.map((event) => {
    const names = { rider: event.rider || "Deleted rider", driver: event.driver || "a deleted driver" };
    if (event.type === "USER_REGISTERED") names.driver = event.driver;
    const text = ACTIVITY[event.type]?.(names) ?? sentence(event.type);
    const when = el("time", "", new Date(event.occurredAt).toLocaleTimeString());
    when.title = new Date(event.occurredAt).toLocaleString();
    const item = el("li", ACTIVITY_STYLE[event.type] || "muted", when, el("span", "", text));
    if (event.rideId && !selectedRide) item.append(rideButton(event.rideId));
    return item;
  }), selectedRide ? "Nothing recorded for this ride" : "Nothing has happened yet");
}

function renderRides() {
  const filter = $("ride-filter").value;
  const open = (ride) => ride.status !== "COMPLETED" && ride.status !== "CANCELLED";
  const rides = latest.rides.filter((ride) =>
    filter === "all" || (filter === "open" ? open(ride) : ride.status === filter));
  fill("rides", rides.map((ride) => {
    const status = badge(ride.status);
    if (ride.cancelReason) status.title = sentence(ride.cancelReason);
    const line = row(rideButton(ride.id), status, ride.rider, ride.driver, fare(ride), payment(ride),
      place(ride.pickupLongitude, ride.pickupLatitude),
      place(ride.destinationLongitude, ride.destinationLatitude), ago(ride.requestedAt));
    line.cells[4].className = "number";
    if (ride.id === selectedRide) line.className = "selected";
    return line;
  }), "No rides to show");
}

function render(overview) {
  latest = overview;
  const c = overview.counts;
  $("counts").replaceChildren(...[
    ["Drivers online", c.driversOnline], ["Drivers on a ride", c.driversBusy], ["Drivers offline", c.driversOffline],
    ["Riders", c.riders], ["Waiting for a driver", c.ridesWaiting], ["Rides in progress", c.ridesActive],
    ["Completed", c.ridesCompleted], ["Cancelled", c.ridesCancelled],
  ].map(([label, value]) => el("div", "", el("dt", "", label), el("dd", "", value.toLocaleString()))));
  renderRides();
  fill("drivers", overview.drivers.map((d) => row(d.name, badge(d.status), rideButton(d.rideId),
    place(d.longitude, d.latitude), lastSeen(d), d.completedRides)), "No drivers yet");
  fill("riders", overview.riders.map((r) => {
    const current = r.rideId == null ? null : el("span", "current", rideButton(r.rideId), badge(r.rideStatus));
    return row(r.name, current, r.totalRides, r.completedRides, r.cancelledRides);
  }), "No riders yet");
}

// ---------- Refreshing ----------

async function refresh() {
  clearTimeout(timer);
  const startedIn = session;
  const ride = selectedRide;
  try {
    const [overview, history] = await Promise.all([
      adminApi("overview"), ride ? adminApi(`rides/${ride}/activity`) : null]);
    if (startedIn !== session) return;
    render(overview);
    if (ride === selectedRide) renderActivity(history ?? overview.activity);
    $("connection").textContent = "Live";
    $("connection").className = "";
  } catch (error) {
    if (startedIn !== session) return;
    if (error.status === 401) return signOut("Your session has expired. Please sign in again.");
    if (error.status === 403) return signOut("This account isn't an admin.");
    console.error(error);
    $("connection").textContent = `${error.message}. Trying again…`;
    $("connection").className = "error";
  }
  clearTimeout(timer);
  timer = setTimeout(refresh, REFRESH_MS);
}

function selectRide(id) {
  selectedRide = id;
  if (latest) renderRides();
  refresh();
}

// ---------- Session ----------

function showDashboard(visible) {
  $("dashboard").hidden = !visible;
  $("sign-in").hidden = visible;
}

function signOut(message = "") {
  session++;
  clearTimeout(timer);
  token = latest = selectedRide = null;
  sessionStorage.removeItem("token");
  $("sign-in-error").textContent = message;
  showDashboard(false);
}

$("sign-in-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const button = event.submitter ?? event.target.querySelector("button");
  button.disabled = true;
  $("sign-in-error").textContent = "";
  try {
    ({ token } = await api("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: $("username").value.trim(), password: $("password").value }),
    }));
    await adminApi("overview"); // also checks that this is an admin
    sessionStorage.setItem("token", token);
    $("password").value = "";
    session++;
    showDashboard(true);
    refresh();
  } catch (error) {
    token = null;
    $("sign-in-error").textContent =
      error.status === 401 ? "Wrong username or password." :
      error.status === 403 ? "This account isn't an admin." : `${error.message}.`;
  } finally {
    button.disabled = false;
  }
});

$("sign-out").addEventListener("click", () => signOut());
$("ride-filter").addEventListener("change", () => latest && renderRides());
$("all-activity").addEventListener("click", () => selectRide(null));
$("dashboard").addEventListener("click", (event) => {
  const ride = event.target.closest("[data-ride]");
  if (ride) selectRide(Number(ride.dataset.ride));
});

showDashboard(!!token);
if (token) refresh();
