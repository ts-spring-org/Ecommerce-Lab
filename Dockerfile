# ============================
# Build Stage
# ============================
FROM maven:3.9.12-eclipse-temurin-17 AS builder

WORKDIR /app

# Copy pom files first (better cache usage)
COPY pom.xml .
COPY */pom.xml ./

# Copy source code
COPY . .

# Build application
RUN mvn clean package -DskipTests

# ============================
# Runtime Stage
# ============================
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# Create non-root user
RUN addgroup -S spring && adduser -S spring -G spring

# Copy generated jar
COPY --from=builder /app/target/*.jar app.jar

RUN chown spring:spring app.jar

USER spring

EXPOSE 8080

ENTRYPOINT ["java","-jar","app.jar"]