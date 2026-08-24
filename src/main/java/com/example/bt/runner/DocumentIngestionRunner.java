package com.example.bt.runner;

import com.example.bt.service.DocumentIngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

@Component
public class DocumentIngestionRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionRunner.class);

    private final DocumentIngestionService documentIngestionService;
    private final ResourcePatternResolver resourcePatternResolver = new PathMatchingResourcePatternResolver();

    public DocumentIngestionRunner(DocumentIngestionService documentIngestionService) {
        this.documentIngestionService = documentIngestionService;
    }

    @Override
    public void run(String... args) throws Exception {
        log.info("=== Starting CRM Document Ingestion Pipeline ===");

        try {
            Resource[] resources = resourcePatternResolver.getResources("classpath:documents/crm/*.md");

            if (resources.length == 0) {
                log.warn("No markdown documents found in classpath:documents/crm/");
                return;
            }

            List<Resource> resourceList = Arrays.asList(resources);
            log.info("Found {} CRM documents to ingest", resourceList.size());

            for (Resource resource : resourceList) {
                String fileName = resource.getFilename();
                log.info("Processing document: {}", fileName);

                String category = determineCategory(fileName);
                documentIngestionService.ingestDocument(resource, category, fileName);
            }

            log.info("=== CRM Document Ingestion Pipeline Completed Successfully ===");

        } catch (IOException e) {
            log.error("Failed to load documents from classpath: {}", e.getMessage(), e);
            throw new RuntimeException("Document ingestion failed", e);
        }
    }

    private String determineCategory(String fileName) {
        if (fileName.contains("khieu-nai") || fileName.contains("complaint")) {
            return "complaint_handling";
        } else if (fileName.contains("doi-tra") || fileName.contains("return")) {
            return "return_policy";
        } else if (fileName.contains("tu-van") || fileName.contains("consulting")) {
            return "product_consulting";
        }
        return "general";
    }
}