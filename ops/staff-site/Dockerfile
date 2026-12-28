ARG RATE_LIMIT_COMMIT=5625512f24f6f59d6f64fb3aafe5eecff0b286db

FROM caddy:2.11.9-builder@sha256:345264d8c6b50f44f4a4d507d4e6b6bcae40eef2f210d70f76e717fd8cc31baf AS caddy-builder
ARG RATE_LIMIT_COMMIT
# The builder image sets XCADDY_SETCAP=1, which adds cap_net_bind_service to the binary. The site runs with
# cap_drop: ALL and no-new-privileges, so the kernel refuses to exec a file carrying capabilities
# ("exec /usr/bin/caddy: operation not permitted" on Bayram). It listens on 8080 and needs none.
ENV XCADDY_SETCAP=0
RUN xcaddy build --with github.com/mholt/caddy-ratelimit@${RATE_LIMIT_COMMIT}

FROM caddy:2.11.9-alpine@sha256:0bbb055bda6793c999bde78b1b5ce3e89f829fb031af2cf50056ea1246559fee
COPY --from=caddy-builder /usr/bin/caddy /usr/bin/caddy

COPY --chown=10001:10001 Caddyfile /etc/caddy/Caddyfile
COPY --chown=10001:10001 index.html app.js styles.css qr.svg logo.svg favicon.svg /srv/
COPY --chown=10001:10001 latest.json /srv/latest-empty.json

USER 10001:10001
EXPOSE 8080
