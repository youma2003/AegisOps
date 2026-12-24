# shield-engine: JVM vs native

Measured on 2026-12-20 with the images and the method of `scripts/compare-jvm-native.sh`: 3 starts of each image, one
at a time, nothing else running in Docker. Start-up time is Quarkus' own "started in"; memory is `docker stats` about
2 seconds after the start, without Kafka and without load.

| | JVM (runs 1, 2, 3) | Native (runs 1, 2, 3) | Median: JVM vs native |
|---|---|---|---|
| Start-up | 1.425 s, 1.282 s, 1.341 s | 0.070 s, 0.045 s, 0.048 s | 1.341 s vs 0.048 s: about 28 times faster |
| Memory | 209.6, 216.3, 205.3 MiB | 31.07, 30.00, 29.95 MiB | 209.6 vs 30.0 MiB: about 7 times less |
| Image size | 651 MB | 298 MB | about 2.2 times smaller |

Machine: Windows 11, Docker Desktop with 20 CPUs and 8 GB of memory.

What this does not show: throughput and memory under load, and the price of native, a build of several minutes
instead of seconds.

To measure again, from the repository root (Docker running, other containers stopped):

```bash
bash shield-engine/scripts/compare-jvm-native.sh
```
