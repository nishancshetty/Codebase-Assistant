# Stage 1: Build React frontend
FROM node:20-alpine AS frontend-build
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Stage 2: Build Java Spring Boot backend with bundled frontend static files
FROM maven:3.9.9-eclipse-temurin-21 AS backend-build
WORKDIR /backend
COPY backend-java/pom.xml ./
RUN mvn -B dependency:go-offline
COPY backend-java/src ./src
RUN mkdir -p ./src/main/resources/static
COPY --from=frontend-build /frontend/dist/ ./src/main/resources/static/
RUN mvn -B clean package -DskipTests

# Stage 3: Minimal runtime tuned for Render Free (512 MB RAM)
FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache git
WORKDIR /app
COPY --from=backend-build /backend/target/codebase-qa-assistant-1.0.0.jar app.jar
COPY backend-java/eval_suites ./eval_suites
EXPOSE 8000
ENTRYPOINT ["java", "-Xmx300m", "-XX:+UseSerialGC", "-jar", "/app/app.jar"]
