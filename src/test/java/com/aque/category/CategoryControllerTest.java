package com.aque.category;

import com.aque.BaseIntegrationTest;
import com.aque.category.dto.request.CategoryRequest;
import com.aque.recurring.RecurringGenerationRepository;
import com.aque.recurring.RecurringTransactionRepository;
import com.aque.transaction.Transaction;
import com.aque.transaction.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CategoryControllerTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private RecurringTransactionRepository recurringRepository;


    @Autowired

    private RecurringGenerationRepository recurringGenerationRepository;

    private Category predefined;
    private Category custom;

    @BeforeEach
    void setupCategories() {
        // transactions e recurring_transactions têm FK pra categories — precisa
        // limpar antes, senão o deleteAll() de uma categoria deixada por outra
        // classe de teste (ex.: RecurringTransactionControllerTest) quebra aqui
        transactionRepository.deleteAll();
        recurringGenerationRepository.deleteAll();
        recurringRepository.deleteAll();
        categoryRepository.deleteAll();

        predefined = new Category();
        predefined.setName("Moradia");
        predefined.setType(CategoryType.DESPESA);
        predefined.setPredefined(true);
        categoryRepository.save(predefined);

        custom = new Category();
        custom.setName("Pet");
        custom.setType(CategoryType.DESPESA);
        custom.setPredefined(false);
        categoryRepository.save(custom);
    }

    @Test
    void listarCategorias_deveRetornarTodas() throws Exception {
        mockMvc.perform(get("/categories")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void listarCategorias_filtrandoPorTipo() throws Exception {
        mockMvc.perform(get("/categories?type=DESPESA")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void criarCategoria_deveRetornar201() throws Exception {
        String body = objectMapper.writeValueAsString(
                new CategoryRequest("Viagem", CategoryType.DESPESA));

        mockMvc.perform(post("/categories")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Viagem"))
                .andExpect(jsonPath("$.predefined").value(false));
    }

    @Test
    void excluirCategoriaPredefinida_deveRetornar400() throws Exception {
        mockMvc.perform(delete("/categories/" + predefined.getId())
                        .header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void excluirCategoriaCustomizada_deveRetornar204() throws Exception {
        mockMvc.perform(delete("/categories/" + custom.getId())
                        .header("Authorization", token))
                .andExpect(status().isNoContent());
    }

    // refreshing never fixes this one, so it must not get the 409 of concurrent changes
    @Test
    void excluirCategoriaEmUso_naoPedeParaAtualizarNemLogaODetalheDoBanco(CapturedOutput output) throws Exception {
        Transaction transaction = new Transaction();
        transaction.setDescription("Compra ficticia");
        transaction.setCategory(custom);
        transaction.setType(CategoryType.DESPESA);
        transaction.setReferenceMonth(10);
        transaction.setReferenceYear(2026);
        transaction.setAmountExpected(BigDecimal.TEN);
        transactionRepository.save(transaction);

        mockMvc.perform(delete("/categories/" + custom.getId())
                        .header("Authorization", token))
                .andExpect(status().isInternalServerError());

        assertThat(output).contains("transactions_category_id_fkey")
                .doesNotContain("Key (id)");
    }

    @Test
    void editarCategoriaPredefinida_deveRetornar400() throws Exception {
        String body = objectMapper.writeValueAsString(
                new CategoryRequest("Moradia Editada", CategoryType.DESPESA));

        mockMvc.perform(put("/categories/" + predefined.getId())
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void categoriaNaoEncontrada_deveRetornar404() throws Exception {
        mockMvc.perform(delete("/categories/00000000-0000-0000-0000-000000000000")
                        .header("Authorization", token))
                .andExpect(status().isNotFound());
    }
}