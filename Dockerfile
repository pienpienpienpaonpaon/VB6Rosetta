FROM maven:3.9.13-eclipse-temurin-21-noble AS build
WORKDIR /build
COPY pom.xml .
COPY config ./config
COPY src ./src
ARG APP_REVISION=unknown
RUN mvn --batch-mode --no-transfer-progress "-Dapp.revision=${APP_REVISION}" verify

FROM eclipse-temurin:21-jre-alpine
ARG APP_VERSION=0.1.0
ARG APP_REVISION=unknown
ARG BUILD_DATE=unknown
ARG VCS_URL=""
LABEL org.opencontainers.image.title="VB6Rosetta" \
      org.opencontainers.image.description="VB6 project/form analyzer generating offline HTML design docs, WPF XAML, and logic specifications" \
      org.opencontainers.image.version="${APP_VERSION}" \
      org.opencontainers.image.revision="${APP_REVISION}" \
      org.opencontainers.image.created="${BUILD_DATE}" \
      org.opencontainers.image.source="${VCS_URL}"
WORKDIR /app
COPY --from=build /build/target/vb6rosetta.jar /app/vb6rosetta.jar
ENTRYPOINT ["java", "-jar", "/app/vb6rosetta.jar"]
