# Build the Spring Boot fat jar with the Maven wrapper (JDK 25), then run it on a JRE-only image as a non-root user.
# OS pinned to Ubuntu 24.04 (-noble): the unsuffixed Temurin tags already point at a newer Ubuntu.
FROM eclipse-temurin:25-jdk-noble AS build

WORKDIR /build
# Dependencies in their own layer: a change to src/ alone does not download them again.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline
COPY src src
# Tests run in CI (`./mvnw -B verify`), not in the image build.
RUN ./mvnw -B -q -DskipTests package

FROM eclipse-temurin:25-jre-noble
RUN useradd --system --no-create-home --shell /bin/sh app
WORKDIR /app
# Fixed path (pom.xml <finalName>): Railway pre-deploy and `railway ssh` run
# `java -jar target/szczur-radar-api.jar <command>` from /app.
COPY --from=build /build/target/szczur-radar-api.jar target/szczur-radar-api.jar
USER app

# No arguments = HTTP server on $PORT; `docker run <image> migrate` = Flyway migrations.
# Memory flags of the server (jvm-memory-limit; the measurement behind -Xmx and the post-merge
# runbook: context/deployment/deploy-plan.md, section jvm-memory-limit):
#   -XX:+UseG1GC                   G1 explicitly, never the Serial GC the JVM picks for 1 CPU or < 1792 MB
#   -Xmx384m                       max heap: 2 x the highest heap after GC measured on production, at least 384 MiB
#   -XX:G1PeriodicGCInterval=60000 a GC every 60 s while idle, so G1 shrinks the heap after the night's run
#   -XX:MinHeapFreeRatio=10, -XX:MaxHeapFreeRatio=30  keep at most 30% of the committed heap free
#   -XX:+ExitOnOutOfMemoryError    exit on OOM, so Railway restarts the container instead of a half-dead JVM
#   -Xlog:gc,gc+init               the GC log on stdout (`Using G1`, `Heap Max Capacity: 384M`, every pause)
# The pre-deploy `migrate` and operator commands replace this ENTRYPOINT and keep the JVM defaults.
# Extra JVM flags: JAVA_TOOL_OPTIONS (read by the JVM before this command line, so it adds a flag
# but cannot change one set here; another GC there stops the start).
ENTRYPOINT ["java", "-XX:+UseG1GC", "-Xmx384m", "-XX:G1PeriodicGCInterval=60000", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:+ExitOnOutOfMemoryError", "-Xlog:gc,gc+init", "-jar", "/app/target/szczur-radar-api.jar"]
