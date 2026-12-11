# syntax=docker/dockerfile:1
FROM node:22-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.28-alpine AS runtime
# Explicitly provide the probe executable instead of assuming curl is installed.
RUN apk add --no-cache wget
COPY --from=nginx_config nginx.conf /etc/nginx/nginx.conf
COPY --from=nginx_config default.conf /etc/nginx/conf.d/default.conf
COPY --from=nginx_config proxy-headers.conf /etc/nginx/proxy-headers.conf
COPY --from=build /build/dist /usr/share/nginx/html
# Public assets retain source modes when Vite copies them. Normalize the served
# tree so archives extracted under a restrictive umask remain readable by nginx.
RUN find /usr/share/nginx/html -type d -exec chmod 0755 '{}' + \
    && find /usr/share/nginx/html -type f -exec chmod 0644 '{}' +
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=5s --retries=3 \
    CMD wget --quiet --tries=1 --timeout=4 --output-document=/dev/null http://127.0.0.1:8080/healthz || exit 1
CMD ["nginx", "-g", "daemon off;"]
