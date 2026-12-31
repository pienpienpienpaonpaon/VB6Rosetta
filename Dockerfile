FROM maven:3.9.13-eclipse-temurin-21-noble AS build
WORKDIR /build
COPY pom.xml .
COPY config ./config
COPY src ./src
RUN mvn --batch-mode --no-transfer-progress verify

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/vb6-docgen.jar /app/vb6-docgen.jar
ENTRYPOINT ["java", "-jar", "/app/vb6-docgen.jar"]
