# Image of the application with its maintenance commands. Built with `docker/build.sh app` from the
# jar that Gradle has created before. See spec/ADR/0014.

ARG JAVA_VERSION
ARG JRE_IMAGE_DIGEST

# The result is the same on every platform, so this runs without emulation.
FROM --platform=$BUILDPLATFORM eclipse-temurin:${JAVA_VERSION}-jre-noble@${JRE_IMAGE_DIGEST} \
    AS layers
WORKDIR /layers
COPY build/libs/sigma.jar .
RUN java -Djarmode=tools -jar sigma.jar extract --layers --destination extracted
# For the volume of the access log, see deploy/compose.yaml.
RUN mkdir -p -m 700 log/sigma


FROM eclipse-temurin:${JAVA_VERSION}-jre-noble@${JRE_IMAGE_DIGEST}
WORKDIR /app
# Only for people who open a shell in the container, for example to read the access log. The name
# belongs to the ID in deploy/compose.yaml.
RUN apt-get update \
 && apt-get install -y --no-install-recommends less \
 && rm -rf /var/lib/apt/lists/* \
 && useradd --uid 10001 --user-group --no-create-home --home-dir /app --shell /bin/bash sigma
# From rarely to frequently changed: an update only downloads the last layers.
COPY --from=layers /layers/extracted/dependencies/ ./
COPY --from=layers /layers/extracted/spring-boot-loader/ ./
COPY --from=layers /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers /layers/extracted/application/ ./
COPY --from=layers --chown=10001:10001 /layers/log/ /var/log/

ARG COMMIT
LABEL org.opencontainers.image.revision=${COMMIT}

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/sigma.jar"]
