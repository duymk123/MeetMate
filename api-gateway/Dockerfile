# syntax=docker/dockerfile:1
# Build từ gốc repo: docker build -f api-gateway/Dockerfile -t meetmate/api-gateway .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY . .
# Cache ~/.m2 giữa các lần build để không tải lại dependency.
RUN --mount=type=cache,target=/root/.m2,sharing=locked sh mvnw -B -q -pl api-gateway -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/api-gateway/target/api-gateway-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
