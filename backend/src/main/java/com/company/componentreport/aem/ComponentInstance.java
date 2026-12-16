package com.company.componentreport.aem;

/** One node in AEM that carries a component id. path is the full JCR path of the node. */
public record ComponentInstance(String path, String componentKey) {}
