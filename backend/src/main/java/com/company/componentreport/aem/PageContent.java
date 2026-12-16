package com.company.componentreport.aem;

import java.time.OffsetDateTime;
import java.util.List;

/** What one scan learns about one AEM page (or Experience Fragment, or template). */
public record PageContent(
        String path,
        String kind,
        String title,
        String language,
        String status,
        OffsetDateTime lastModified,
        List<ComponentInstance> instances) {}
