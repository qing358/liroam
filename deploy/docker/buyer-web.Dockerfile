FROM node:22-alpine
WORKDIR /app

RUN apk add --no-cache tzdata curl && \
    cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY apps/buyer-web/.output /app/.output

ENV TZ=Asia/Shanghai \
    NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=39010 \
    NUXT_SITE_URL=https://mymanyou.com \
    NUXT_PUBLIC_BUYER_API_URL=https://api.mymanyou.com

EXPOSE 39010

CMD ["node", "/app/.output/server/index.mjs"]
