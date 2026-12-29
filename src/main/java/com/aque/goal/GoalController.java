package com.aque.goal;

import com.aque.goal.dto.request.GoalOrderRequest;
import com.aque.goal.dto.request.GoalRequest;
import com.aque.goal.dto.response.AvailabilityResponse;
import com.aque.goal.dto.response.GoalResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/goals")
@RequiredArgsConstructor
@Tag(name = "Metas", description = "Caixinhas da casa")
@SecurityRequirement(name = "Bearer")
public class GoalController {

    private final GoalService goalService;

    @Operation(
            summary = "Listar caixinhas",
            description = "Retorna as ativas na ordem de prioridade e depois as concluídas, da mais recente para a mais antiga",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
            }
    )
    @GetMapping
    public ResponseEntity<List<GoalResponse>> findAll() {
        return ResponseEntity.ok(goalService.findAll());
    }

    @Operation(
            summary = "Livre para guardar no mês",
            description = "Sobrou (receitas pagas menos despesas pagas) menos o já guardado e as despesas "
                    + "pendentes do mês corrente. Pode ser negativo.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Valores do mês corrente")
            }
    )
    @GetMapping("/availability")
    public ResponseEntity<AvailabilityResponse> availability() {
        return ResponseEntity.ok(goalService.availability());
    }

    @Operation(
            summary = "Criar caixinha",
            description = "Cria uma caixinha no fim da ordem. Valor alvo e data são opcionais.",
            responses = {
                    @ApiResponse(responseCode = "201", description = "Caixinha criada com sucesso",
                            content = @Content(schema = @Schema(implementation = GoalResponse.class))),
                    @ApiResponse(responseCode = "400", description = "Dados inválidos",
                            content = @Content)
            }
    )
    @PostMapping
    public ResponseEntity<GoalResponse> create(@Valid @RequestBody GoalRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(goalService.create(request));
    }

    @Operation(
            summary = "Editar caixinha",
            description = "Substitui nome, valor alvo e data da caixinha",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Caixinha atualizada com sucesso",
                            content = @Content(schema = @Schema(implementation = GoalResponse.class))),
                    @ApiResponse(responseCode = "400", description = "Dados inválidos",
                            content = @Content),
                    @ApiResponse(responseCode = "404", description = "Caixinha não encontrada",
                            content = @Content),
                    @ApiResponse(responseCode = "409", description = "Caixinha já concluída",
                            content = @Content)
            }
    )
    @PutMapping("/{id}")
    public ResponseEntity<GoalResponse> update(
            @Parameter(description = "ID da caixinha") @PathVariable UUID id,
            @Valid @RequestBody GoalRequest request) {
        return ResponseEntity.ok(goalService.update(id, request));
    }

    @Operation(
            summary = "Concluir caixinha",
            description = "Grava a data de conclusão e libera os ativos ligados, que voltam a ficar pendentes",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Caixinha concluída com sucesso",
                            content = @Content(schema = @Schema(implementation = GoalResponse.class))),
                    @ApiResponse(responseCode = "404", description = "Caixinha não encontrada",
                            content = @Content),
                    @ApiResponse(responseCode = "409", description = "Caixinha já concluída",
                            content = @Content)
            }
    )
    @PostMapping("/{id}/complete")
    public ResponseEntity<GoalResponse> complete(
            @Parameter(description = "ID da caixinha") @PathVariable UUID id) {
        return ResponseEntity.ok(goalService.complete(id));
    }

    @Operation(
            summary = "Excluir caixinha",
            description = "Exclui uma caixinha. Os ativos ligados a ela voltam a ficar pendentes.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Caixinha excluída com sucesso"),
                    @ApiResponse(responseCode = "404", description = "Caixinha não encontrada",
                            content = @Content)
            }
    )
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@Parameter(description = "ID da caixinha") @PathVariable UUID id) {
        goalService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Ordenar caixinhas",
            description = "Salva a ordem de prioridade. A lista deve trazer exatamente as caixinhas ativas.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Ordem salva com sucesso"),
                    @ApiResponse(responseCode = "400", description = "Lista vazia ou diferente das caixinhas ativas",
                            content = @Content)
            }
    )
    @PutMapping("/order")
    public ResponseEntity<Void> reorder(@Valid @RequestBody GoalOrderRequest request) {
        goalService.reorder(request);
        return ResponseEntity.noContent().build();
    }
}
