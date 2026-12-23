# Images for CI and development of the Notenverwaltung. Built with docker/build.sh [ci|dev],
# versions are defined in docker/versions.env. See spec/architecture.md, section 7.3.

ARG JAVA_VERSION
ARG JDK_IMAGE_DIGEST

# Helper stage: jars of the Playwright CLI from Maven Central. Not part of any image, only mounted
# while installing Chromium.
FROM scratch AS playwright-cli
ARG PLAYWRIGHT_VERSION
ARG MAVEN=https://repo1.maven.org/maven2/com/microsoft/playwright
ADD ${MAVEN}/playwright/${PLAYWRIGHT_VERSION}/playwright-${PLAYWRIGHT_VERSION}.jar \
    ${MAVEN}/driver/${PLAYWRIGHT_VERSION}/driver-${PLAYWRIGHT_VERSION}.jar \
    ${MAVEN}/driver-bundle/${PLAYWRIGHT_VERSION}/driver-bundle-${PLAYWRIGHT_VERSION}.jar \
    /jars/


########## ci: everything `./gradlew check` needs ##########
FROM eclipse-temurin:${JAVA_VERSION}-jdk-noble@${JDK_IMAGE_DIGEST} AS ci
ARG POSTGRES_MAJOR
ENV DEBIAN_FRONTEND=noninteractive

# 1. Postgres from the PGDG repository, without a cluster and without a service.
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl postgresql-common \
 && sed -ri 's/^#?create_main_cluster.*/create_main_cluster = false/' \
        /etc/postgresql-common/createcluster.conf \
 && grep -qx 'create_main_cluster = false' /etc/postgresql-common/createcluster.conf \
 && curl -fsSL -o /usr/share/keyrings/pgdg.asc https://www.postgresql.org/media/keys/ACCC4CF8.asc \
 && echo "deb [signed-by=/usr/share/keyrings/pgdg.asc] https://apt.postgresql.org/pub/repos/apt noble-pgdg main" \
        > /etc/apt/sources.list.d/pgdg.list \
 && apt-get update \
 && apt-get install -y --no-install-recommends postgresql-${POSTGRES_MAJOR:?} \
 && rm -rf /var/lib/apt/lists/*
ENV PATH=/usr/lib/postgresql/${POSTGRES_MAJOR}/bin:${PATH}

# 2. User dev (UID 1000). The base image uses UID 1000 for `ubuntu`, which is removed.
#    The directories are mount targets and must belong to dev.
RUN userdel --remove ubuntu \
 && useradd --uid 1000 --user-group --create-home --home-dir /home/dev --shell /bin/bash dev \
 && install -d -o dev -g dev /home/dev/.gradle /home/dev/.config /home/dev/.claude /work

# 3. System libraries for Chromium, then Chromium itself (without Firefox and WebKit). Only the
#    headless shell is installed: tests run without a window, full Chromium would add 417 MB.
#    libatomic1 is needed by the Node bundled with the Playwright library (also in the tests).
ENV PLAYWRIGHT_BROWSERS_PATH=/opt/playwright
RUN --mount=type=bind,from=playwright-cli,source=/jars,target=/playwright-cli \
    apt-get update \
 && apt-get install -y --no-install-recommends libatomic1 \
 && java -cp '/playwright-cli/*' com.microsoft.playwright.CLI install-deps chromium \
 && rm -rf /var/lib/apt/lists/* /tmp/*
RUN --mount=type=bind,from=playwright-cli,source=/jars,target=/playwright-cli \
    java -cp '/playwright-cli/*' com.microsoft.playwright.CLI install --only-shell chromium \
 && chmod -R a+rX /opt/playwright \
 && rm -rf /tmp/*
# Set only after the installation: if the library in Gradle does not match the version in the image,
# the test fails instead of silently downloading a second browser.
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1

USER dev
WORKDIR /work


########## dev: ci plus tools for the devcontainer ##########
FROM ci AS dev
ARG NODE_VERSION
ARG NODE_SHA256_ARM64
ARG NODE_SHA256_X64
ARG CLAUDE_CODE_VERSION
ARG CODEX_VERSION
USER root

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
        git gh openssh-client less ripgrep fish xz-utils jq unzip zip file make \
 && rm -rf /var/lib/apt/lists/*

# Node, only for the agents. The checksums of the official archive are in versions.env.
RUN case "$(dpkg --print-architecture)" in \
        arm64) arch=arm64; sum="${NODE_SHA256_ARM64:?}" ;; \
        amd64) arch=x64;   sum="${NODE_SHA256_X64:?}" ;; \
        *) echo "unknown architecture" >&2; exit 1 ;; \
    esac \
 && file="node-v${NODE_VERSION:?}-linux-${arch}.tar.xz" \
 && cd /tmp \
 && curl -fsSLO "https://nodejs.org/dist/v${NODE_VERSION}/${file}" \
 && echo "${sum}  ${file}" | sha256sum -c - \
 && tar -xJf "${file}" -C /usr/local --strip-components=1 --no-same-owner \
        --exclude='*/CHANGELOG.md' --exclude='*/README.md' --exclude='*/LICENSE' \
 && rm -rf /tmp/*

# The agents come last, they change most often. Update them via versions.env.
ENV DISABLE_AUTOUPDATER=1
RUN npm install -g --no-fund --no-audit --allow-scripts=@anthropic-ai/claude-code \
        "@anthropic-ai/claude-code@${CLAUDE_CODE_VERSION:?}" "@openai/codex@${CODEX_VERSION:?}" \
 && rm -rf /root/.npm /tmp/*

USER dev
