package com.example.halfautocallsheet.sheets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(properties = {"intake.mode=google", "intake.google.client-id=test-client",
        "intake.google.spreadsheet-id=test-sheet", "intake.owners=가상 담당자"})
class GoogleModeTests {

    @Autowired
    WebApplicationContext context;

    @Test
    void routesToGoogleModeAndRequiresAnAuthorizedBrowserSession() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).build();
        api.perform(get("/api/candidates/options")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("google"));
        api.perform(get("/api/google/session")).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.connected").value(false));
        var redirect = api.perform(get("/api/google/connect")).andExpect(status().isSeeOther())
                .andReturn().getResponse().getHeader("Location");
        assertThat(redirect).startsWith("https://accounts.google.com/o/oauth2/v2/auth?")
                .contains("code_challenge_method=S256");
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"candidateId":"01234567","selections":{"owner":"가상 담당자","consent":"Y"}}
                        """))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").exists());
    }
}
