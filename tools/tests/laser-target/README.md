# Enderic Laser target regression

These native dedicated-server checks exercise the actual Oritech block entity in an isolated NeoForge 26.1.2 runtime. Use a disposable test runtime containing the built Oritech JAR and its dependencies, never a production world. Set `server-ip=127.0.0.1`, `online-mode=false` and a loopback-only free port before running.

Run `python run.py --runtime /absolute/path/to/disposable/runtime --java /path/to/java --neoforge-version 26.1.2.129`. The runner compiles the test-only mod against that runtime, boots it with a fixture flag, runs `lasertargetregression`, checks the JSON result, and stops its own process. `--expect-crash` instead verifies the original null-direction failure after a real block break.

The fixed checks cover missing and zero scan directions, invalid designators, queued area targets, normal multi-block mining and drops, repeated idle scans, the real server-tick/energy path, and persisted direction/owner/inventory. Tests do not log in a real player, submit network messages, or require client changes. Fabric and graphical-client behavior are not tested by this harness.
