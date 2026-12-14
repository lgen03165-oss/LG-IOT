# 物联网服务端；设备监听端口须通过环境配置显式启用。
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY ./target/mlr-module-iot-server.jar app.jar
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms512m -Xmx512m"
EXPOSE 48083
CMD exec java ${JAVA_OPTS} -Djava.security.egd=file:/dev/./urandom -jar app.jar
