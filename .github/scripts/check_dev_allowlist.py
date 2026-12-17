import argparse
import ipaddress
import json
import subprocess
import sys


ANNOTATION = "nginx.ingress.kubernetes.io/whitelist-source-range"


def load_allowlist():
    result = subprocess.run(
        [
            "kubectl", "--request-timeout=10s", "-n", "laa-data-user-api-dev",
            "get", "ingress", "laa-data-user-api-ingress", "-o", "json",
        ],
        check=True,
        capture_output=True,
        text=True,
    )
    ingress = json.loads(result.stdout)
    value = ingress.get("metadata", {}).get("annotations", {}).get(ANNOTATION)
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"Ingress annotation {ANNOTATION} is missing or empty")
    try:
        return [ipaddress.ip_network(entry.strip(), strict=False) for entry in value.split(",")]
    except ValueError as exc:
        raise ValueError(f"Invalid address or network in ingress allowlist: {exc}") from exc


def main():
    parser = argparse.ArgumentParser(description="Check an IP against the live dev ingress allowlist.")
    parser.add_argument("ip", nargs="?", help="IP address to check; prompted for if omitted")
    args = parser.parse_args()
    try:
        raw_ip = args.ip if args.ip is not None else input("IP address: ")
        address = ipaddress.ip_address(raw_ip.strip())
        networks = load_allowlist()
    except (ValueError, EOFError) as exc:
        print(f"Error: {exc or 'No IP address provided'}", file=sys.stderr)
        return 2
    except FileNotFoundError:
        print("Error: kubectl is not installed or not on PATH", file=sys.stderr)
        return 2
    except subprocess.CalledProcessError as exc:
        print(f"Error reading dev ingress: {exc.stderr.strip() or exc}", file=sys.stderr)
        return 2

    if any(address in network for network in networks):
        print(f"{address} is allowed by the dev ingress allowlist.")
        return 0
    print(f"{address} is not allowed by the dev ingress allowlist.")
    return 1


if __name__ == "__main__":
    sys.exit(main())
