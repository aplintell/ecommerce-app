# Runs the jar built on the host: sh ./mvnw -DskipTests package
FROM eclipse-temurin:21-jre

WORKDIR /app
COPY target/ecommerce-app-0.0.1-SNAPSHOT.jar app.jar

# No root inside the container.
USER 10001:10001

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
