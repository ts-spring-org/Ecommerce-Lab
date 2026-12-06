FROM maven:3.9.12-eclipse-temurin-17 AS builder

WORKDIR /app

COPY . .

RUN mvn clean package -pl Inventory -am -DskipTests

FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

COPY --from=builder \
    /app/Inventory/target/*.jar \
    app.jar

EXPOSE 8082

ENTRYPOINT ["java","-jar","app.jar"]