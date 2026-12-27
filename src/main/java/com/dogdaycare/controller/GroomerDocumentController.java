package com.dogdaycare.controller;

import com.dogdaycare.service.GroomerDocumentAccessService;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.prepost.PreAuthorize;

import org.springframework.stereotype.Controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/groomer/requests")
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerDocumentController {

    private final GroomerDocumentAccessService documentAccessService;

    public GroomerDocumentController(
            GroomerDocumentAccessService documentAccessService
    ) {

        this.documentAccessService = documentAccessService;
    }

    @GetMapping("/{requestId}/documents/{source}/{documentId}")
    public ResponseEntity<Resource> openDocument(
            @PathVariable Long requestId,
            @PathVariable String source,
            @PathVariable Long documentId
    ) {

        var document = documentAccessService
                .resolveDocument(
                        requestId,
                        source,
                        documentId
                )
                .orElse(null);

        if (document == null) {

            return ResponseEntity.notFound().build();
        }

        Resource resource =
                new FileSystemResource(document.path());

        ContentDisposition disposition =
                (document.inline()
                        ? ContentDisposition.inline()
                        : ContentDisposition.attachment())
                        .filename(document.filename())
                        .build();

        return ResponseEntity.ok()
                .contentType(document.mediaType())
                .contentLength(document.sizeBytes())
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition.toString()
                )
                .header(
                        "X-Content-Type-Options",
                        "nosniff"
                )
                .header(
                        "Content-Security-Policy",
                        "sandbox; default-src 'none'"
                )
                .body(resource);
    }
}