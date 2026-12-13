# syntax=docker/dockerfile:1
# Build từ gốc repo: docker build -f auth-service/Dockerfile -t meetmate/auth-service .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY . .
# Cache ~/.m2 giữa các lần build để không tải lại dependency.
RUN --mount=type=cache,target=/root/.m2,sharing=locked sh mvnw -B -q -pl auth-service -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/auth-service/target/auth-service-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
