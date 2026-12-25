# The s7 command in a container, to run `s7 serve` as a service. Put s7.jar (the self-contained jar of a
# release) next to this file, then: docker build -t s7-serve .
# The digest is the one of the multi-platform index.
FROM eclipse-temurin:21-jre-noble@sha256:24993b031606539deb2743c4623a63285995177fcabbf8f99378a241dddab5f7
RUN printf '#!/bin/sh\nexec java -jar /opt/s7/s7.jar "$@"\n' > /usr/local/bin/s7 \
    && chmod 0755 /usr/local/bin/s7 \
    && useradd --system --uid 10001 --create-home --home-dir /home/s7 --shell /usr/sbin/nologin s7 \
    && mkdir -p /etc/s7 /opt/s7 /var/lib/s7 \
    && chown 10001:10001 /var/lib/s7 \
    && chmod 0700 /var/lib/s7
# After mkdir: --chmod also sets the mode of a directory that COPY makes.
COPY --chmod=0644 s7.jar /opt/s7/s7.jar
ENV S7_CONFIG_DIR=/etc/s7 S7_STATE_DIR=/var/lib/s7
USER 10001:10001
WORKDIR /home/s7
EXPOSE 102/tcp
ENTRYPOINT ["s7"]
CMD ["serve", "/etc/s7/serve.json"]
# Last, so that another version uses the layers above again.
ARG VERSION=dev
ARG REVISION=unknown
ARG CREATED=1970-01-01T00:00:00Z
LABEL org.opencontainers.image.title="s7comm-cli" \
      org.opencontainers.image.description="Read, write and simulate SIMATIC S7 CPUs" \
      org.opencontainers.image.vendor="Monindo" \
      org.opencontainers.image.licenses="AGPL-3.0-only" \
      org.opencontainers.image.source="https://github.com/monindo/s7comm-cli" \
      org.opencontainers.image.version="$VERSION" \
      org.opencontainers.image.revision="$REVISION" \
      org.opencontainers.image.created="$CREATED" \
      org.opencontainers.image.base.name="docker.io/library/eclipse-temurin:21-jre-noble"
