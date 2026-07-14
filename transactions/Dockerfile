# Use a lightweight Java 17 runtime
FROM eclipse-temurin:17-jre

LABEL authors="Erik Miranda"

# Set the working directory
WORKDIR /app

# Copy the generated JAR
COPY target/transactions-0.0.1-SNAPSHOT.jar app.jar

# Expose Spring Boot port
EXPOSE 8080

# Start the application
ENTRYPOINT ["java","-jar","app.jar"]