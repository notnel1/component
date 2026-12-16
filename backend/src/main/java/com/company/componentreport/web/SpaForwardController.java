package com.company.componentreport.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Sends browser routes of the React app to index.html so a refresh or a shared link works. */
@Controller
public class SpaForwardController {

    @GetMapping({"/", "/components/**", "/product-teams", "/product-teams/**", "/scans"})
    public String index() {
        return "forward:/index.html";
    }
}
