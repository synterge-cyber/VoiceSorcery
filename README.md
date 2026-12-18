# VoiceSorcery

Fabric mod for Minecraft 1.21.11 (Java 21). See [`docs/plan.md`](docs/plan.md) for scope and the phase plan.

## How to run

The mod compiles for Java 21, but Fabric Loom 1.19 requires the Gradle JVM to be JDK 25 (matching the official Fabric 1.21.11 template CI). Point `JAVA_HOME` at a JDK 25 install, then from the repository root:

```bash
export JAVA_HOME=/path/to/jdk-25

# Build and run unit tests
./gradlew build test

# Launch the development client
./gradlew runClient

# Launch the development dedicated server (accept the Minecraft EULA in run/eula.txt on first launch)
./gradlew runServer
```

The dev server run also loads Spark (`/spark profiler`) for profiling; Spark is not part of the mod jar and is not loaded by the client run.

## License

Template files are available under the CC0 license; see `LICENSE`.
