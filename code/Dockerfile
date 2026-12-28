FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY offline-m2/ offline-m2/
COPY offline-m2.sha256 ./
RUN sha256sum --check --quiet offline-m2.sha256
COPY server/pom.xml ./
COPY server/src/main/ src/main/
RUN mvn --offline --batch-mode --no-transfer-progress \
    -Dmaven.repo.local=/build/offline-m2 -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir -p /data && chown 10001:10001 /data
COPY --from=build /build/target/hotel-server-0.1.0.jar ./hotel.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-Xmx224m", "-XX:ActiveProcessorCount=1", "-jar", "/app/hotel.jar", "--spring.profiles.active=lab5"]
