FROM node:22-alpine AS frontend-build
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
ARG VITE_KAKAO_MAP_KEY
ENV VITE_KAKAO_MAP_KEY=${VITE_KAKAO_MAP_KEY}
ENV VITE_API_BASE_URL=
RUN npm run build

FROM maven:3.9-eclipse-temurin-25-alpine AS backend-build
WORKDIR /app
COPY backend/pom.xml ./pom.xml
COPY backend/maven-settings.xml ./maven-settings.xml
RUN mvn -s ./maven-settings.xml -B -ntp -DskipTests dependency:go-offline
COPY backend/src ./src
COPY --from=frontend-build /app/frontend/dist/ ./src/main/resources/static/
RUN mvn -s ./maven-settings.xml -B -ntp -o -DskipTests package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=backend-build /app/target/CafeInsight-0.0.1-SNAPSHOT.jar /app/app.jar
EXPOSE 10000
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "-jar", "/app/app.jar"]
