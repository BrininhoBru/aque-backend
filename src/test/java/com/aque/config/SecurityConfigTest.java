package com.aque.config;

import com.aque.BaseIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class SecurityConfigTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflight_origemPermitida_retornaCabecalhoCors() throws Exception {
        mockMvc.perform(options("/categories")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
    }

    @Test
    void preflight_origemNaoPermitida_semCabecalhoCors() throws Exception {
        mockMvc.perform(options("/categories")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void requisicaoSemOrigin_fluxoProxy_continuaFuncionando() throws Exception {
        mockMvc.perform(get("/categories")
                        .header("Authorization", token))
                .andExpect(status().isOk());
    }

    @Test
    void patch_origemPermitida_chegaAoController() throws Exception {
        mockMvc.perform(patch("/transactions/00000000-0000-0000-0000-000000000000/payment")
                        .header("Origin", "http://localhost:4200")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaid\": null}"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
    }

    @Test
    void patch_origemNaoPermitida_recusadoPeloCors() throws Exception {
        mockMvc.perform(patch("/transactions/00000000-0000-0000-0000-000000000000/payment")
                        .header("Origin", "https://evil.example.com")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaid\": null}"))
                .andExpect(status().isForbidden())
                .andExpect(content().string("Invalid CORS request"));
    }
}
