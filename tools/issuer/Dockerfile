# QAYYID licence issuer GUI. No private key is ever baked in: it is created on first run, encrypted, inside the /data volume.
FROM node:22-alpine
WORKDIR /app
COPY qayyid-issuer.mjs server.mjs plans.json ./
COPY gui ./gui
RUN mkdir /data && chown node:node /data
ENV QAYYID_HOST=0.0.0.0 QAYYID_PORT=8787 QAYYID_DIR=/data NODE_ENV=production
VOLUME /data
EXPOSE 8787
USER node
HEALTHCHECK --interval=30s --timeout=5s CMD wget -q -O /dev/null http://127.0.0.1:8787/api/state || exit 1
CMD ["node", "server.mjs"]
