FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /workspace
COPY . .
ARG MODULE
# The cache keeps the downloaded libraries, so a change of code does not fetch them again for every service.
RUN --mount=type=cache,target=/root/.m2 mvn -B -pl ${MODULE} -am package -DskipTests
RUN cp ${MODULE}/target/*-SNAPSHOT.jar /app.jar
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app.jar app.jar
USER 10001:10001
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]
