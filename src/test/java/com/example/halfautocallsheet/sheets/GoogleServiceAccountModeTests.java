package com.example.halfautocallsheet.sheets;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.halfautocallsheet.intake.CandidateRoster;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(properties = "intake.mode=google")
class GoogleServiceAccountModeTests {

    @Autowired
    WebApplicationContext context;

    @MockitoBean
    GoogleServiceAccount serviceAccount;

    @MockitoBean
    GoogleSheetsGateway sheets;

    @Test
    void checksTheSheetAndRegistersWithoutABrowserLogin() throws Exception {
        when(serviceAccount.enabled()).thenReturn(true);
        when(serviceAccount.configured()).thenReturn(true);
        when(serviceAccount.accessToken()).thenReturn("service-token");
        when(sheets.configured()).thenReturn(true);
        when(sheets.register(argThat(candidate -> candidate.candidateId().equals("01234567")
                && "테스트 콜 담당자".equals(candidate.selections().get("owner"))), eq("service-token")))
                .thenReturn(new CandidateRoster.Result(true, 6));

        var api = MockMvcBuilders.webAppContextSetup(context).build();
        api.perform(get("/api/google/session")).andExpect(status().isOk())
                .andExpect(jsonPath("$.loginRequired").value(false))
                .andExpect(jsonPath("$.connected").value(true));
        api.perform(get("/api/google/check")).andExpect(status().isOk())
                .andExpect(jsonPath("$.readable").value(true));
        verify(sheets).verifyConnection("service-token");
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON).content("""
                {"candidateId":"01234567","selections":{"owner":"테스트 콜 담당자","consent":"N"}}
                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rowNumber").value(6));

        when(serviceAccount.configured()).thenReturn(false);
        api.perform(get("/api/google/session")).andExpect(status().isOk())
                .andExpect(jsonPath("$.loginRequired").value(false))
                .andExpect(jsonPath("$.configured").value(false));
        api.perform(get("/api/google/check")).andExpect(status().isServiceUnavailable());
    }
}
