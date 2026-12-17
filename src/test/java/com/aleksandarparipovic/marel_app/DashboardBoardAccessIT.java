package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may read which part of the control board, over HTTP. */
class DashboardBoardAccessIT extends AbstractIntegrationTest {

    private static final String[] FLOOR = {
            "/shift-gaps", "/shift-gaps/earlier", "/agenda", "/payroll-month", "/catalog"};

    @Autowired private WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void buildMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void floorAnswers(int expected) throws Exception {
        for (String path : FLOOR) {
            mvc.perform(get("/api/dashboard" + path)).andExpect(status().is(expected));
        }
    }

    @Test
    @WithMockUser(roles = "supervisor")
    @DisplayName("the administrator reads every part")
    void administrator() throws Exception {
        floorAnswers(200);
        mvc.perform(get("/api/dashboard/orders")).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders").isArray())
                .andExpect(jsonPath("$.delivered.total").isNumber());
        mvc.perform(post("/api/dashboard/shift-gaps/reviews")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"gaps\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "commercial")
    @DisplayName("commercial reads the orders and its answers, nothing of the floor")
    void commercial() throws Exception {
        floorAnswers(403);
        mvc.perform(get("/api/dashboard/orders")).andExpect(status().isOk());
        mvc.perform(get("/api/dashboard/my-answers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.windowDays").value(7));
        mvc.perform(delete("/api/dashboard/shift-gaps/reviews?ids=1")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "production_coordinator")
    @DisplayName("the coordinator reads the orders, nothing of the floor")
    void coordinator() throws Exception {
        floorAnswers(403);
        mvc.perform(get("/api/dashboard/orders")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "accountant")
    @DisplayName("the accountant reads neither")
    void accountant() throws Exception {
        floorAnswers(403);
        mvc.perform(get("/api/dashboard/orders")).andExpect(status().isForbidden());
    }
}
