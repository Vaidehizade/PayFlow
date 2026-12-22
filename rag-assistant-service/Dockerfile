# syntax=docker/dockerfile:1
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -pl rag-assistant-service -am package -DskipTests

# Spring AI's TransformersEmbeddingModel downloads its ONNX model + tokenizer from GitHub over
# plain java.net.HttpURLConnection at application startup by default. In some Docker network
# environments that legacy HTTP client is unreliable against GitHub's CDN (large-file redirects
# to media.githubusercontent.com time out / get refused) even though curl against the exact same
# URLs on the exact same network succeeds every time. Baking the model into the image at build
# time — using curl, not Java's HTTP client — sidesteps that unreliability entirely, and as a
# bonus means no multi-hundred-MB download on every container start.
FROM curlimages/curl:latest AS model
WORKDIR /models
RUN curl -fsSL -o tokenizer.json \
      https://raw.githubusercontent.com/spring-projects/spring-ai/main/models/spring-ai-transformers/src/main/resources/onnx/all-MiniLM-L6-v2/tokenizer.json && \
    curl -fsSL -o model.onnx \
      https://github.com/spring-projects/spring-ai/raw/main/models/spring-ai-transformers/src/main/resources/onnx/all-MiniLM-L6-v2/model.onnx

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/rag-assistant-service/target/rag-assistant-service-*.jar app.jar
COPY --from=model /models /app/models
EXPOSE 8085
ENTRYPOINT ["java", "-Djava.net.preferIPv4Stack=true", "-jar", "app.jar"]
