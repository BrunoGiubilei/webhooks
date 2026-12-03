# syntax=docker/dockerfile:1

# ---- 1) extracao das camadas do jar -------------------------------
# O jar e gerado FORA da imagem (./mvnw -DskipTests package): build e
# empacotamento sao passos separados no pipeline, e a imagem nao
# re-resolve dependencias do Maven.
FROM eclipse-temurin:21-jre AS camadas
WORKDIR /build
COPY target/*.jar app.jar
# Camadas do Spring Boot: dependencies (muda raramente) / snapshot-dependencies /
# spring-boot-loader / application (muda a cada commit). Ordem importa: o que
# muda menos entra primeiro, para o cache do Docker aproveitar.
RUN java -Djarmode=tools -jar app.jar extract --layers --destination /extraido \
 && mv /extraido/application/*.jar /extraido/app.jar

# ---- 2) imagem final ----------------------------------------------
FROM eclipse-temurin:21-jre
# Usuario sem privilegio: se a aplicacao for comprometida, nao roda como root.
RUN groupadd --system --gid 1001 app \
 && useradd --system --uid 1001 --gid app --home-dir /app --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=camadas --chown=app:app /extraido/dependencies/lib ./lib
COPY --from=camadas --chown=app:app /extraido/app.jar ./app.jar
USER app
EXPOSE 8080
# JAVA_TOOL_OPTIONS e lido pelo proprio JVM: aparece no log ("Picked up ...").
# MaxRAMPercentage faz o heap seguir o LIMITE do container (cgroup), nao a RAM
# da maquina. ExitOnOutOfMemoryError evita ficar vivo em estado degradado.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
