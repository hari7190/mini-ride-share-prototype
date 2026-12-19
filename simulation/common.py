"""Shared by drivers.py and riders.py: API calls, saved accounts and clean shutdown."""
import argparse
import json
import math
import os
import pathlib
import random
import secrets
import signal
import threading
import time
import urllib.error
import urllib.request

CENTER = (-79.3832, 43.6532)  # downtown Toronto, as longitude, latitude
stopping = threading.Event()


def parse_args(description, default_count):
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument("--url", default="http://192.168.2.203", help="address of the cluster's ingress")
    parser.add_argument("--count", type=int, default=default_count)
    args = parser.parse_args()
    args.url = args.url.rstrip("/")
    return args


def random_point(radius_km):
    distance, angle = radius_km * math.sqrt(random.random()), random.uniform(0, 2 * math.pi)
    return move(CENTER, distance * math.cos(angle), distance * math.sin(angle))


def move(point, east_km, north_km):
    lon, lat = point
    return lon + east_km / (111.32 * math.cos(math.radians(lat))), lat + north_km / 110.57


def as_text(point):
    return f"{point[0]:.5f},{point[1]:.5f}"


def pause(shortest, longest):
    """Waits a random time, or until the script is stopped."""
    stopping.wait(random.uniform(shortest, longest))


class User:
    """A signed-in simulated user. Failed calls return status 0 instead of raising."""

    def __init__(self, url, name, password, role):
        self.url, self.name, self.password, self.role, self.token = url, name, password, role, None

    def log(self, message):
        print(f"{time.strftime('%H:%M:%S')}  {self.name:<20} {message}", flush=True)

    def send(self, method, path, body=None):
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(f"{self.url}/api/{path}", data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=15) as response:
                status, text = response.status, response.read().decode()
        except urllib.error.HTTPError as error:
            status, text = error.code, error.read().decode()
        except OSError as error:  # unreachable, refused or timed out
            return 0, str(error)
        try:
            return status, json.loads(text)
        except ValueError:
            return status, text

    def call(self, method, path, body=None):
        status, result = self.send(method, path, body)
        if status == 401 and self.sign_in():  # tokens last 24 hours
            status, result = self.send(method, path, body)
        return status, result

    def sign_in(self):
        self.token = None
        credentials = {"username": self.name, "password": self.password, "role": self.role}
        status, result = self.send("POST", "auth/login", credentials)
        if status == 401:  # no such user yet
            self.send("POST", "auth/register", credentials)
            status, result = self.send("POST", "auth/login", credentials)
        if status != 200:
            self.log(f"could not sign in (status {status}), will try again")
            return False
        self.token = result["token"]
        return True


def run(args, role, behave):
    """Runs behave(user) in a thread per user until Ctrl-C, reusing the same accounts each time."""
    path = pathlib.Path(__file__).with_name(f".accounts-{role.lower()}.json")
    saved = json.loads(path.read_text()) if path.exists() else {}
    if args.url not in saved:
        saved[args.url] = {"prefix": f"sim-{secrets.token_hex(2)}", "password": secrets.token_hex(16)}
        with open(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as file:
            json.dump(saved, file, indent=2)
    account = saved[args.url]

    def live(user):
        while not stopping.is_set() and not user.sign_in():
            pause(3, 6)
        if user.token:
            behave(user)

    print(f"Simulating {args.count} {role.lower()}s on {args.url}. Press Ctrl-C to stop.", flush=True)
    threads = [threading.Thread(target=live, args=[
        User(args.url, f"{account['prefix']}-{role.lower()}-{number}", account["password"], role)])
        for number in range(1, args.count + 1)]
    for number in (signal.SIGINT, signal.SIGTERM):
        signal.signal(number, signal.default_int_handler)  # raises KeyboardInterrupt below
    try:
        for thread in threads:
            thread.start()
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        # Not set in a signal handler: that can deadlock if the main thread is using the event
        stopping.set()
    for number in (signal.SIGINT, signal.SIGTERM):
        signal.signal(number, lambda *_: os._exit(1))  # a second Ctrl-C quits at once
    print("Stopping: closing open rides first (Ctrl-C again to quit now)...", flush=True)
    for thread in threads:
        if thread.ident:  # not started if stopped straight away
            thread.join()
