FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace
COPY --chmod=0755 mvnw ./
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY src/main/ src/main/
RUN ./mvnw -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-noble
RUN groupadd --system --gid 10001 giacpe \
    && useradd --system --no-create-home --uid 10001 --gid giacpe giacpe
WORKDIR /app
COPY --from=build /workspace/target/giacpe-*.jar /app/giacpe.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/giacpe.jar"]
