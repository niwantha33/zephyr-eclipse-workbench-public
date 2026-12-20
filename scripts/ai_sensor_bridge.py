#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Forward explicitly selected local console sample lines to Studio loopback capture."""
import argparse
import re
import socket
import sys
import time


def forward(stream, port, features, count, timeout):
    deadline = time.monotonic() + timeout
    seq = 0
    last = -1
    # stdin requires a producer that closes or emits data; a blocking stdin read
    # cannot enforce the deadline independently. The Studio receiver always times out.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        while seq < count:
            if time.monotonic() >= deadline:
                raise ValueError("Bridge deadline exceeded")
            raw = stream.readline(257)
            if not raw:
                raise ValueError("Console ended or timed out before all samples")
            if len(raw) > 256 or not raw.endswith(b"\n"):
                raise ValueError("Overlong or incomplete console line")
            line = raw.rstrip(b"\r\n")
            if line.startswith(b"AI_SENSOR_ERROR"):
                raise ValueError("Target reported a sensor error")
            if not line.startswith(b"ZEWAI1,"):
                continue
            fields = line.decode("ascii").split(",")
            if (len(fields) != features + 3 or fields[1] != str(seq)
                    or not re.fullmatch(r"0|[1-9][0-9]{0,17}", fields[2])
                    or any(not re.fullmatch(r"0|[1-9][0-9]{0,2}", f)
                           or int(f) > 127 for f in fields[3:])):
                raise ValueError("Invalid sensor packet or sequence")
            timestamp = int(fields[2])
            if timestamp <= last:
                raise ValueError("Non-monotonic sensor timestamp")
            sock.sendto(line, ("127.0.0.1", port))
            seq += 1
            last = timestamp
    return seq


def forward_telemetry(stream, port, count, timeout):
    """Framing only; the Studio independently validates model shape and logits."""
    deadline = time.monotonic() + timeout
    seq = 0
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        while seq < count:
            if time.monotonic() >= deadline:
                raise ValueError("Telemetry bridge deadline exceeded")
            raw = stream.readline(513)
            if not raw or len(raw) > 512 or not raw.endswith(b"\n"):
                raise ValueError("Incomplete, overlong or timed-out console line")
            line = raw.rstrip(b"\r\n")
            if not line.startswith(b"ZEWAI-T1,"):
                continue
            fields = line.decode("ascii").split(",")
            if (len(fields) < 10 or not re.fullmatch(r"[a-f0-9]{64}", fields[1])
                    or fields[2] != str(seq)):
                raise ValueError("Invalid target telemetry framing or sequence")
            sock.sendto(line, ("127.0.0.1", port))
            seq += 1
    return seq


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--port", type=int, default=49170)
    p.add_argument("--features", type=int)
    p.add_argument("--target-telemetry", action="store_true")
    p.add_argument("--samples", type=int, required=True)
    p.add_argument("--timeout", type=int, default=30)
    source = p.add_mutually_exclusive_group(required=True)
    source.add_argument("--stdin", action="store_true")
    source.add_argument("--serial", help="Explicit local serial device, no discovery")
    p.add_argument("--baud", type=int, default=115200)
    p.add_argument("--reviewed-local-serial", action="store_true")
    args = p.parse_args()
    if (not 1024 <= args.port <= 65535 or (not args.target_telemetry and (args.features is None or not 1 <= args.features <= 16))
            or not 1 <= args.samples <= 2048 or not 1 <= args.timeout <= 120
            or not 1200 <= args.baud <= 3000000):
        p.error("Invalid capture bounds")
    def relay(stream):
        if args.target_telemetry:
            return forward_telemetry(stream, args.port, args.samples, args.timeout)
        return forward(stream, args.port, args.features, args.samples, args.timeout)
    if args.stdin:
        n = relay(sys.stdin.buffer)
    else:
        if not args.reviewed_local_serial:
            p.error("Serial mode requires an independently reviewed local pyserial environment")
        import serial
        # Use the explicit physical port API, not serial_for_url.
        # Opening a serial device can change control lines on some boards.
        with serial.Serial(args.serial, args.baud, timeout=1) as stream:
            n = relay(stream)
    print(f"Forwarded {n} packets; receiver must independently confirm complete capture")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, UnicodeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
