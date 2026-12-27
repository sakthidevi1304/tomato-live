package tomato_live.evaluation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.evaluation.actors.enabled=false")
@AutoConfigureMockMvc
class EvaluationActorDisabledIntegrationTests {
    @Autowired private MockMvc mockMvc;

    @Test
    void disabledFeatureFlagBlocksActorCreation() throws Exception {
        mockMvc.perform(post("/api/eval/actors").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riders\":1,\"restaurants\":1,\"customers\":1,"
                                + "\"near\":{\"lat\":1.3,\"lng\":103.8},\"rider_capacity\":2}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Evaluation actor creation is disabled."));
    }
}
