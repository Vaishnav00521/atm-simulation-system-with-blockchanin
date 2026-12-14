#!/usr/bin/env bash
# Runs LoadTest.java inside the network of a load-test stack.
#   loadtest/run.sh <compose project> app=atm target=backend:8081 users=10000 ramp=100 hold=150
set -euo pipefail
cd "$(dirname "$0")"
here=$(pwd -W 2>/dev/null || pwd)
project=$1
shift
MSYS_NO_PATHCONV=1 docker run --rm --name "loadgen-$project" --network "${project}_default" \
  --ulimit nofile=1048576:1048576 --sysctl net.ipv4.ip_local_port_range="1024 65535" --memory 2200m \
  -v "$here:/lt:ro" -w /tmp eclipse-temurin:21-jdk java -Xmx1500m /lt/LoadTest.java "$@"
