FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY web/package.json web/package-lock.json web/
RUN npm --prefix web ci
COPY tsconfig.json ./
COPY src src
COPY web web
RUN npm run build

FROM node:24-alpine
ENV NODE_ENV=production HOST=0.0.0.0 PORT=8787 MCP_PORT=8788
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force
COPY --from=build /app/dist dist
COPY --from=build /app/web/dist web/dist
# The INDB workbook, loaded into the database at start (see src/nutrition/indb.ts).
COPY data data
# The server runs cloudflared itself when public access is switched on in Settings (a static Go binary).
COPY --from=cloudflare/cloudflared:2026.12.2 /usr/local/bin/cloudflared /usr/local/bin/cloudflared
USER node
EXPOSE 8787 8788
HEALTHCHECK --interval=30s --timeout=5s CMD node -e "fetch('http://127.0.0.1:8787/api/health').then(r=>process.exit(r.ok?0:1),()=>process.exit(1))"
CMD ["node", "dist/index.js"]
