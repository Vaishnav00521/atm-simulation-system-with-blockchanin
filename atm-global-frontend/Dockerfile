# Build from the repository root (the npm workspace lives there):
#   docker build -f atm-global-frontend/Dockerfile .
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
COPY atm-global-frontend/package.json atm-global-frontend/
RUN npm ci --no-audit --no-fund
COPY atm-global-frontend atm-global-frontend
# Empty means: the API on port 8081 of the host that serves the page, when that is localhost
ARG VITE_API_URL=
ENV VITE_API_URL=$VITE_API_URL
# Address of the separate business app to link to; empty shows no link
ARG VITE_CASHFLOW_URL=
ENV VITE_CASHFLOW_URL=$VITE_CASHFLOW_URL
RUN npm run build --workspace=atm-global-frontend

# Runs as an ordinary user, so it listens on 8080
FROM nginxinc/nginx-unprivileged:alpine
# Takes the security fixes that the base image does not have yet (build with --pull --no-cache to refresh)
USER root
RUN apk upgrade --no-cache
USER 101
COPY --from=build /app/atm-global-frontend/dist /usr/share/nginx/html
COPY atm-global-frontend/nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 8080
