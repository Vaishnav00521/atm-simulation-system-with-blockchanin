FROM node:22-alpine AS build
WORKDIR /web
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:alpine
# Takes the security fixes that the base image does not have yet (build with --pull --no-cache to refresh)
USER root
RUN apk upgrade --no-cache
USER 101
# Room for many people at once (the default is 1024 connections for each processor)
RUN sed -i -E 's/worker_connections +[0-9]+;/worker_connections 16384;/' /etc/nginx/nginx.conf \
    && sed -i '1i worker_rlimit_nofile 65536;' /etc/nginx/nginx.conf \
    && grep -q 'worker_connections 16384;' /etc/nginx/nginx.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist /usr/share/nginx/html
EXPOSE 8080
