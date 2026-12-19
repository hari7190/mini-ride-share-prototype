#!/usr/bin/env python3
"""Simulates drivers: they move around, accept or decline rides, and finish them.

    python3 simulation/drivers.py --count 5

Ctrl-C finishes their current rides and takes them offline.
"""
import random
import time

from common import as_text, move, parse_args, pause, random_point, run, stopping

DECLINE_CHANCE = 0.15
AREA_KM = 5


def drive(driver):
    position, target = random_point(AREA_KM), random_point(AREA_KM)

    def report_location():
        """Moves up to 300 m towards a random target and reports the new position."""
        nonlocal position, target
        east = (target[0] - position[0]) * 80.5
        north = (target[1] - position[1]) * 110.57
        distance = (east ** 2 + north ** 2) ** 0.5
        if distance < 0.3:
            target = random_point(AREA_KM)
        else:
            position = move(position, east / distance * 0.3, north / distance * 0.3)
        driver.call("PATCH", "locationtracker/update", {"currentLocation": as_text(position)})

    def current_ride():
        status, ride = driver.call("GET", "driver/ride-request")
        return ride if status == 200 else None

    report_location()
    # A new driver exists in driver-service only once it has handled the registration event
    while not stopping.is_set() and driver.call("POST", "driver/go-online")[0] != 200:
        pause(1, 2)
    driver.log("online")

    finish_at = {}  # ride id -> when this trip ends
    while not stopping.is_set():
        report_location()
        ride = current_ride()
        if ride and ride["status"] == "MATCHED":
            pause(1, 4)  # thinking it over
            if random.random() < DECLINE_CHANCE:
                if driver.call("POST", "driver/decline-ride", {"rideId": ride["rideId"]})[0] == 200:
                    driver.log(f"declined ride {ride['rideId']}")
            elif driver.call("POST", "driver/accept-ride")[0] == 200:
                driver.log(f"accepted ride {ride['rideId']}")
        elif ride and ride["status"] == "ACCEPTED":
            ends = finish_at.setdefault(ride["rideId"], time.monotonic() + random.uniform(10, 30))
            if time.monotonic() >= ends and driver.call("POST", "driver/ride-finished")[0] == 200:
                driver.log(f"finished ride {ride['rideId']}")
        pause(1.5, 2.5)

    for _ in range(10):  # a ride can still arrive while closing the last one
        if driver.call("POST", "driver/go-offline")[0] == 200:
            driver.log("offline")
            return
        ride = current_ride()
        if ride and ride["status"] == "MATCHED":
            driver.call("POST", "driver/decline-ride", {"rideId": ride["rideId"]})
        elif ride:
            driver.call("POST", "driver/ride-finished")
        time.sleep(0.5)
    driver.log("could not go offline, so may still be offered rides")


if __name__ == "__main__":
    run(parse_args("Simulate drivers", 5), "DRIVER", drive)
