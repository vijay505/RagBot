# 1. Build Frontend
FROM node:18-alpine as ui-build
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN npm install
COPY frontend/ ./
RUN npm run build

# 2. Build Backend
FROM maven:3.9-eclipse-temurin-17-alpine as app-build
WORKDIR /app
COPY pom.xml .
COPY src ./src
# Copy React build to Spring Boot static folder
COPY --from=ui-build /app/frontend/build ./src/main/resources/static
RUN mvn clean package -DskipTests -P!local-frontend

# 3. Run Application
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN apt-get update && apt-get install -y tesseract-ocr && rm -rf /var/lib/apt/lists/*
COPY --from=app-build /app/target/*.jar ragbot.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "ragbot.jar"]
