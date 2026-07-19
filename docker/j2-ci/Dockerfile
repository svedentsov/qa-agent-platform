ARG BASE_IMAGE=gradle@sha256:dae150d9066fc04a791ec7f0adc1a0eb4e867f11d76d03063ee0a60e5da56149

FROM ${BASE_IMAGE} AS dependency-seed

USER root
RUN mkdir -p /j2-read-only-cache && chown gradle:gradle /j2-read-only-cache

USER gradle
WORKDIR /seed
COPY --chown=gradle:gradle build.gradle settings.gradle gradle.properties gradle.lockfile ./
COPY --chown=gradle:gradle gradle ./gradle
COPY --chown=gradle:gradle config ./config
COPY --chown=gradle:gradle src/main/resources/assistant-contract ./src/main/resources/assistant-contract

RUN gradle --no-daemon --dependency-verification strict orchestrationDependencyIntegrityGate \
    && cp -a /home/gradle/.gradle/caches/modules-2 /j2-read-only-cache/ \
    && cd /j2-read-only-cache \
    && find modules-2 -type f -print0 | LC_ALL=C sort -z | xargs -0 -r sha256sum > cache-manifest.sha256 \
    && sha256sum cache-manifest.sha256 > cache-manifest.digest \
    && chmod -R a-w /j2-read-only-cache

FROM ${BASE_IMAGE}

LABEL com.svedentsov.qa.j2.sandbox="v1" \
      com.svedentsov.qa.j2.gradle="8.14.5" \
      com.svedentsov.qa.j2.java="21.0.11+10-LTS"

USER root
COPY --from=dependency-seed /j2-read-only-cache /opt/j2-read-only-cache

USER gradle
WORKDIR /workspace
