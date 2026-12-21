FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
ARG MODULE
COPY . .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -DskipTests -pl "$MODULE" -am package \
    && java -Djarmode=tools -jar "$MODULE/target/$MODULE.jar" extract \
        --destination /release --application-filename application.jar

FROM eclipse-temurin:21-jre-alpine
ARG MODULE
RUN addgroup -S urbanfix && adduser -S urbanfix -G urbanfix
WORKDIR /app
COPY --from=build /release/ /app/
USER urbanfix
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/application.jar"]
