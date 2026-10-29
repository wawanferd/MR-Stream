# Build from the repository root (see deploy/docker-compose.yml): the image also
# needs the bundled extensions/ folder next to the server.
FROM node:22-alpine
WORKDIR /app
COPY server/package.json server/package-lock.json ./
RUN npm ci --omit=dev
COPY server/src ./src
COPY extensions ./extensions
ENV BUILTIN_EXTENSIONS_DIR=/app/extensions
RUN mkdir -p data/extensions && chown -R node:node data
USER node
EXPOSE 8080
CMD ["node", "src/index.js"]
