# syntax=docker/dockerfile:1

# Χτίσιμο: Corretto, γιατί το build.gradle ζητά JDK 21 της Amazon (toolchain).
FROM amazoncorretto:21-alpine AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY src src
# Τα tests θέλουν Testcontainers (Docker μέσα στο Docker)· τρέχουν έξω από το image.
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootJar --no-daemon -x test

FROM amazoncorretto:21-alpine
WORKDIR /app
RUN addgroup -S galaxis && adduser -S galaxis -G galaxis \
    && mkdir -p uploads logs && chown galaxis:galaxis uploads logs
COPY --from=build /src/build/libs/*-SNAPSHOT.jar app.jar
USER galaxis
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
