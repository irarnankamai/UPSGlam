
# =========================================================
# PROYECTO: UPSGlam
# COMPONENTE: Backend Java Spring WebFlux
# =========================================================

# ETAPA 1: Compilacion
FROM eclipse-temurin@sha256:eb239215d8ac266fa3bee3a79b24274dcfb53ce7e762d24d2147685435b1aaec AS build

WORKDIR /build

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN sed -i 's/\r$//' mvnw \
    && chmod +x mvnw

RUN ./mvnw -B -ntp dependency:go-offline

COPY src/ src/

RUN ./mvnw -B -ntp clean package -DskipTests \
    && cp target/upsglam-backend-1.0.0-SNAPSHOT.jar /build/app.jar

# ETAPA 2: Ejecucion
FROM eclipse-temurin@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c

LABEL org.opencontainers.image.title="UPSGlam Backend Java"
LABEL org.opencontainers.image.description="Backend reactivo Spring WebFlux"
LABEL org.opencontainers.image.version="1.0.0"

WORKDIR /app

# Herramienta para comprobaciones de salud.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# Usuario sin privilegios administrativos.
RUN groupadd --system upsglam \
    && useradd --system --gid upsglam \
       --no-create-home upsglam

COPY --from=build --chown=upsglam:upsglam /build/app.jar /app/app.jar

ENV SERVER_PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.awt.headless=true"

USER upsglam

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl --fail --silent --max-time 3 http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

