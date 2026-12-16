package com.company.componentreport.github;

import java.time.OffsetDateTime;

/** A component as declared in a GitHub repository. */
public record ComponentDeclaration(
        String componentKey,
        String name,
        String description,
        String componentType,
        String componentFormat,
        String repository,
        String folder,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public ComponentDeclaration withDates(OffsetDateTime created, OffsetDateTime updated) {
        return new ComponentDeclaration(componentKey, name, description, componentType, componentFormat,
                repository, folder, created, updated);
    }
}
