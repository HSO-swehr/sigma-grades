# Images für CI und Entwicklung der Notenverwaltung. Gebaut wird mit docker/build.sh [ci|dev],
# die Versionen stehen in docker/versions.env. Siehe spec/docker-plan.md.

ARG JAVA_VERSION
ARG JDK_IMAGE_DIGEST

# Hilfsstufe: Jars der Playwright-CLI aus Maven Central. Landet in keinem Image, wird nur beim
# Installieren von Chromium eingebunden.
FROM scratch AS playwright-cli
ARG PLAYWRIGHT_VERSION
ARG MAVEN=https://repo1.maven.org/maven2/com/microsoft/playwright
ADD ${MAVEN}/playwright/${PLAYWRIGHT_VERSION}/playwright-${PLAYWRIGHT_VERSION}.jar \
    ${MAVEN}/driver/${PLAYWRIGHT_VERSION}/driver-${PLAYWRIGHT_VERSION}.jar \
    ${MAVEN}/driver-bundle/${PLAYWRIGHT_VERSION}/driver-bundle-${PLAYWRIGHT_VERSION}.jar \
    /jars/


########## ci: alles, was `./gradlew check` braucht ##########
FROM eclipse-temurin:${JAVA_VERSION}-jdk-noble@${JDK_IMAGE_DIGEST} AS ci
ARG POSTGRES_MAJOR
ENV DEBIAN_FRONTEND=noninteractive

# 1. Postgres aus dem PGDG-Repository, ohne Cluster und ohne Dienst.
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

# 2. Benutzer dev (UID 1000). Das Basis-Image belegt UID 1000 mit `ubuntu`, der wird entfernt.
#    Die Verzeichnisse sind Ziele von Einbindungen und müssen dev gehören.
RUN userdel --remove ubuntu \
 && useradd --uid 1000 --user-group --create-home --home-dir /home/dev --shell /bin/bash dev \
 && install -d -o dev -g dev /home/dev/.gradle /home/dev/.config /home/dev/.claude /work

# 3. Systembibliotheken für Chromium, dann Chromium selbst (ohne Firefox und WebKit). Installiert
#    wird nur die Headless Shell: Tests laufen ohne Fenster, das volle Chromium wären 417 MB mehr.
#    libatomic1 braucht das Node, das die Playwright-Bibliothek mitbringt (auch in den Tests).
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
# Erst nach der Installation setzen: Passt die Bibliothek in Gradle nicht zur Version im Image,
# schlägt der Test fehl, statt still einen zweiten Browser zu laden.
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1

USER dev
WORKDIR /work


########## dev: ci plus Werkzeuge für den Devcontainer ##########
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

# Node, nur für die Agenten. Die Prüfsummen des offiziellen Archivs stehen in versions.env.
RUN case "$(dpkg --print-architecture)" in \
        arm64) arch=arm64; sum="${NODE_SHA256_ARM64:?}" ;; \
        amd64) arch=x64;   sum="${NODE_SHA256_X64:?}" ;; \
        *) echo "unbekannte Architektur" >&2; exit 1 ;; \
    esac \
 && file="node-v${NODE_VERSION:?}-linux-${arch}.tar.xz" \
 && cd /tmp \
 && curl -fsSLO "https://nodejs.org/dist/v${NODE_VERSION}/${file}" \
 && echo "${sum}  ${file}" | sha256sum -c - \
 && tar -xJf "${file}" -C /usr/local --strip-components=1 --no-same-owner \
        --exclude='*/CHANGELOG.md' --exclude='*/README.md' --exclude='*/LICENSE' \
 && rm -rf /tmp/*

# Die Agenten zuletzt, sie ändern sich am häufigsten. Aktualisiert wird über versions.env.
ENV DISABLE_AUTOUPDATER=1
RUN npm install -g --no-fund --no-audit --allow-scripts=@anthropic-ai/claude-code \
        "@anthropic-ai/claude-code@${CLAUDE_CODE_VERSION:?}" "@openai/codex@${CODEX_VERSION:?}" \
 && rm -rf /root/.npm /tmp/*

USER dev
