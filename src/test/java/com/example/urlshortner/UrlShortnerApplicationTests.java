package com.example.urlshortner;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UrlShortnerApplicationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createsRedirectsAndTracksAnalyticsForAShortUrl() throws Exception {
        var createResponse = mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "integration-test")
                        .content("""
                                {"targetUrl":"https://example.com/landing"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        var code = objectMapper.readTree(createResponse.getResponse().getContentAsString())
                .get("code").asText();

        mockMvc.perform(get("/{code}", code).header("Referer", "integration-test"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/landing"));

        mockMvc.perform(get("/api/v1/urls/{code}/analytics", code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClicks").value(1));
    }

    @Test
    void orchestrationApiExposesContextDrivenPlanAndApprovalGate() throws Exception {
        var startResponse = mockMvc.perform(post("/api/v1/orchestrations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scenario":"GREENFIELD",
                                  "highImpact":true,
                                  "approved":false,
                                  "clarificationProvided":false,
                                  "requirementText":"Preserve the legacy API and review authentication."
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("WAITING_FOR_APPROVAL"))
                .andExpect(jsonPath("$.dependencyGraph['compatibility-scan']").exists())
                .andExpect(jsonPath("$.dependencyGraph['security-review']").exists())
                .andReturn();
        var workflowId = objectMapper.readTree(startResponse.getResponse().getContentAsString())
                .get("id").asText();

        mockMvc.perform(post("/api/v1/orchestrations/{id}/approve", workflowId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.metrics.successRate").value(1.0));
    }
}
