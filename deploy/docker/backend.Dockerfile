FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

ARG JAR_FILE
ARG SERVER_PORT=39888

RUN apk add --no-cache tzdata curl && \
    cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY deploy/dev-assets /app/static
COPY ${JAR_FILE} /app/app.jar

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-Xms256m -Xmx1g" \
    SPRING_PROFILES_ACTIVE="prod" \
    SERVER_PORT=${SERVER_PORT} \
    SPRING_WEB_RESOURCES_STATIC_LOCATIONS="file:/app/static/,classpath:/static/" \
    SPRING_MVC_STATIC_PATH_PATTERN="/static/**"

EXPOSE ${SERVER_PORT}

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar --spring.profiles.active=${SPRING_PROFILES_ACTIVE} --server.port=${SERVER_PORT}"]
