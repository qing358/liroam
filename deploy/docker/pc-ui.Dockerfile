FROM nginx:stable-alpine

ARG DIST_DIR=shop/lilishop-ui/manager/dist

COPY ${DIST_DIR} /usr/share/nginx/html
RUN rm -f /usr/share/nginx/html/config.local.js
COPY deploy/docker/pc-ui-nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
