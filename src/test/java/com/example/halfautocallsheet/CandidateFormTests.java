package com.example.halfautocallsheet;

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

@SpringBootTest(properties = {"intake.mode=demo", "intake.owners=테스트 담당"})
class CandidateFormTests {

    @Autowired
    WebApplicationContext context;

    @Test
    void exposesOptionsAndRegistersOnceUsingTheOriginalCandidateId() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).build();
        api.perform(get("/api/candidates/options")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("demo"))
                .andExpect(jsonPath("$.fields[0].choices[0]").value("테스트 담당"));
        var body = """
                {"candidateId":"01234567","selections":{"owner":"  직접 입력한 담당자  ","license":"미보유","consent":"Y"}}
                """;
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rowNumber").value(6));
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.rowNumber").value(6));
    }

    @Test
    void rejectsMissingConsentAndUnknownOrInvalidChoices() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).build();
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"candidateId":"02345678","selections":{"earnings":"없는 선택지","fixedStatus":"완료"}}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.owner").exists())
                .andExpect(jsonPath("$.fields.consent").exists())
                .andExpect(jsonPath("$.fields.earnings").exists())
                .andExpect(jsonPath("$.fields.selections").exists());
        api.perform(post("/api/candidates").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"candidateId":"1234567","selections":{"consent":"N"}}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.candidateId").exists());
    }
}
