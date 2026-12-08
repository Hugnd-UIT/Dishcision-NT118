FROM node:20-alpine AS builder
WORKDIR /app

RUN corepack enable && corepack prepare pnpm@latest --activate

COPY package.json pnpm-lock.yaml pnpm-workspace.yaml* ./
RUN pnpm install --frozen-lockfile

COPY . .
RUN pnpm run build

FROM nginx:alpine AS runner

COPY --from=builder /app/dist /usr/share/nginx/html

RUN printf 'server {\n\
    listen 80;\n\
    server_name localhost;\n\
    client_max_body_size 20M;\n\
    resolver 127.0.0.11 valid=30s;\n\
\n\
    location /api/ {\n\
        set $backend http://backend:3000;\n\
        proxy_pass $backend$request_uri;\n\
        proxy_http_version 1.1;\n\
        proxy_set_header Host $http_host;\n\
        proxy_set_header X-Real-IP $remote_addr;\n\
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;\n\
        proxy_set_header X-Forwarded-Proto $scheme;\n\
    }\n\
\n\
    location /uploads/ {\n\
        set $backend http://backend:3000;\n\
        proxy_pass $backend$request_uri;\n\
        proxy_set_header Host $http_host;\n\
    }\n\
\n\
    location = /health {\n\
        set $backend http://backend:3000;\n\
        proxy_pass $backend$request_uri;\n\
        proxy_set_header Host $http_host;\n\
    }\n\
\n\
    location / {\n\
        root /usr/share/nginx/html;\n\
        index index.html index.htm;\n\
        try_files $uri $uri/ /index.html;\n\
    }\n\
}\n' > /etc/nginx/conf.d/default.conf

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
