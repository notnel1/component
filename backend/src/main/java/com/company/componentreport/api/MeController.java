package com.company.componentreport.api;

import com.company.componentreport.config.AppProperties;
import com.company.componentreport.config.CurrentUser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    private final AppProperties properties;

    public MeController(AppProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/me")
    public Map<String, Object> me() {
        CurrentUser.User user = CurrentUser.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", user.name());
        result.put("email", user.email());
        result.put("ssoEnabled", properties.security().enabled());
        result.put("enableLogin", properties.security().enableLogin());
        result.put("signedIn", CurrentUser.isSignedIn());
        result.put("aemAuthorUrl", properties.aem().authorUrl());
        return result;
    }
}
