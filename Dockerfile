FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY gradle gradle
COPY gradlew .
COPY build.gradle .
COPY settings.gradle .
COPY src src
RUN chmod +x gradlew && ./gradlew bootJar -x test

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/build/libs/lingua-mastery-api-0.0.1-SNAPSHOT.jar app.jar
RUN adduser -D -H app
USER app
# 記憶體用完就結束，讓 Render 自動重啟，不要卡在半死不活的狀態
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=35", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
