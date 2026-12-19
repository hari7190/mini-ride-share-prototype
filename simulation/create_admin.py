#!/usr/bin/env python3
"""Creates an admin account for the dashboard, or makes an existing account an admin.

    python3 simulation/create_admin.py <username>

The public API cannot create admins, so this sets the role in the database through kubectl.
"""
import argparse
import getpass
import subprocess
import sys

from common import User

parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
parser.add_argument("username")
parser.add_argument("--url", default="http://192.168.2.203")
parser.add_argument("--context", default="microk8s", help="kubectl context")
args = parser.parse_args()

# Signing in first proves that an existing account is yours
user = User(args.url.rstrip("/"), args.username, getpass.getpass("Password: "), "RIDER")
if not user.password:
    sys.exit("The password cannot be empty")
if not user.sign_in():
    sys.exit("Could not sign in. If the username is already taken, check the password or pick another name.")

result = subprocess.run(
    ["kubectl", "--context", args.context, "exec", "-i", "-n", "dev", "deploy/postgres-db-postgres", "--",
     "sh", "-c", 'psql -v ON_ERROR_STOP=1 -v name="$1" -qAt -U "$POSTGRES_USER" -d rideshare', "sh", args.username],
    input="UPDATE users SET role = 'ADMIN' WHERE username = :'name' RETURNING username;\n",
    capture_output=True, text=True)
if result.returncode or args.username not in result.stdout.splitlines():
    sys.exit(f"Could not set the role:\n{result.stderr}")
print(f"{args.username} is now an admin")
