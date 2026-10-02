FROM maven:3.9.11-eclipse-temurin-21@sha256:6fdc855a6ed81d288ca7ca37ac6ff5e9308b612485c0801d70b25a858c83d237 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:21-jre@sha256:49e21e16e3c86eb7816a44a67549910ed090fbeb40c29c525d58bf5e02e91b0f AS jre

FROM pgvector/pgvector:pg17-bookworm
COPY --from=jre /opt/java/openjdk /opt/java/openjdk
ENV JAVA_HOME=/opt/java/openjdk
ENV PATH="${JAVA_HOME}/bin:${PATH}"
RUN apt-get update && apt-get install -y --no-install-recommends fontconfig libfreetype6 socat && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/target/cloudtea-backend-*.jar app.jar
COPY fonts /app/fonts
COPY cloud-demo-entrypoint.sh /app/cloud-demo-entrypoint.sh
RUN chmod 755 /app/cloud-demo-entrypoint.sh && mkdir -p /app/data/uploads /app/data/marketing && chown -R postgres:postgres /app
EXPOSE 8082
ENTRYPOINT ["/app/cloud-demo-entrypoint.sh"]
