package com.example.bt.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Service
public class DocumentIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);

    private final VectorStore vectorStore;
    private final TokenTextSplitter textSplitter;

    public DocumentIngestionService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
        this.textSplitter = new TokenTextSplitter(600, 120, 10000, 0, true);
    }

    @Transactional
    public void ingestDocument(Resource resource, String category, String sourceFile) {
        if (resource == null) {
            log.error("Resource is null");
            throw new IllegalArgumentException("Resource cannot be null");
        }

        if (!resource.exists()) {
            log.error("Document file does not exist: {}", resource.getDescription());
            throw new IllegalArgumentException("Document file does not exist: " + resource.getDescription());
        }

        try {
            log.info("Starting document ingestion: category={}, sourceFile={}", category, sourceFile);

            String filePath = resource.getFile().getAbsolutePath();
            MarkdownDocumentReader reader = new MarkdownDocumentReader(filePath);
            List<Document> documents = reader.get();

            if (documents.isEmpty()) {
                log.warn("No documents found in resource: {}", resource.getDescription());
                return;
            }

            List<Document> chunks = textSplitter.split(documents);

            for (Document chunk : chunks) {
                Map<String, Object> metadata = chunk.getMetadata();
                metadata.put("category", category);
                metadata.put("source_file", sourceFile);
            }

            vectorStore.add(chunks);

            log.info("Successfully ingested {} chunks from {}", chunks.size(), sourceFile);

        } catch (IOException e) {
            log.error("IO error reading document {}: {}", sourceFile, e.getMessage(), e);
            throw new RuntimeException("Failed to read document: " + sourceFile, e);
        } catch (Exception e) {
            log.error("Unexpected error during document ingestion {}: {}", sourceFile, e.getMessage(), e);
            throw new RuntimeException("Failed to ingest document: " + sourceFile, e);
        }
    }

    @Transactional
    public void ingestDocuments(List<Resource> resources, String category) {
        for (Resource resource : resources) {
            String sourceFile = resource.getFilename() != null ? resource.getFilename() : resource.getDescription();
            ingestDocument(resource, category, sourceFile);
        }
    }
}