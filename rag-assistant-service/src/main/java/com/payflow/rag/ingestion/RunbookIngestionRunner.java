package com.payflow.rag.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/**
 * Loads every runbook under classpath:runbooks/*.md into pgvector on startup. Each runbook here
 * is short enough to embed as a single chunk — for a larger corpus this is where Spring AI's
 * TokenTextSplitter would come in, to keep chunks within the embedding model's context window and
 * overlap them so a resolution step is never cut mid-sentence.
 *
 * Idempotent on purpose: the document id is a deterministic UUID derived from the filename (not a
 * random one), so re-running ingestion on every restart is a safe upsert instead of creating
 * duplicate rows — the same idempotency principle used everywhere else in this platform, applied
 * to the ingestion pipeline too.
 */
@Component
public class RunbookIngestionRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RunbookIngestionRunner.class);

    private final VectorStore vectorStore;
    private final ResourceLoader resourceLoader;

    public RunbookIngestionRunner(VectorStore vectorStore, ResourceLoader resourceLoader) {
        this.vectorStore = vectorStore;
        this.resourceLoader = resourceLoader;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver(resourceLoader);
        Resource[] runbooks = resolver.getResources("classpath:runbooks/*.md");

        for (Resource runbook : runbooks) {
            String filename = runbook.getFilename();
            String failureCode = failureCodeFromFilename(filename);
            // getInputStream() (not getFile()) so this also works when packaged inside a jar,
            // where classpath resources aren't addressable as plain filesystem files.
            String content = new String(runbook.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            Document document = Document.builder()
                    .id(UUID.nameUUIDFromBytes(filename.getBytes(StandardCharsets.UTF_8)).toString())
                    .text(content)
                    .metadata(Map.of("filename", filename, "failureCode", failureCode))
                    .build();

            vectorStore.add(java.util.List.of(document));
            log.info("Ingested runbook {} (failureCode={})", filename, failureCode);
        }
        log.info("Runbook ingestion complete: {} documents", runbooks.length);
    }

    private String failureCodeFromFilename(String filename) {
        return filename == null ? "" : filename.replace(".md", "");
    }
}
