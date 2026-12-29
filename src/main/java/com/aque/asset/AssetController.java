package com.aque.asset;

import com.aque.asset.dto.request.AssetGoalRequest;
import com.aque.asset.dto.request.AssetRequest;
import com.aque.asset.dto.response.AssetResponse;
import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.asset.dto.response.NetWorthResponse;
import com.aque.asset.dto.response.PluggyConnectionResponse;
import com.aque.pluggy.PluggySyncService;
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
@RequestMapping("/assets")
@RequiredArgsConstructor
@Tag(name = "Patrimônio", description = "Gerenciamento de ativos e investimentos")
@SecurityRequirement(name = "Bearer")
public class AssetController {

    private final AssetService assetService;
    private final PluggySyncService pluggySyncService;

    @Operation(
            summary = "Listar ativos",
            description = "Retorna todos os ativos. Filtre por pessoa usando o parâmetro `personId`.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
            }
    )
    @GetMapping
    public ResponseEntity<List<AssetResponse>> findAll(
            @Parameter(description = "Filtrar por pessoa") @RequestParam(required = false) UUID personId) {
        return ResponseEntity.ok(assetService.findAll(personId));
    }

    @Operation(
            summary = "Patrimônio total",
            description = "Retorna a soma do valor atual de todos os ativos",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Total retornado com sucesso")
            }
    )
    @GetMapping("/net-worth")
    public ResponseEntity<NetWorthResponse> getNetWorth() {
        return ResponseEntity.ok(assetService.getNetWorth());
    }

    @Operation(
            summary = "Criar ativo",
            description = "Cria um novo ativo/investimento",
            responses = {
                    @ApiResponse(responseCode = "201", description = "Ativo criado com sucesso",
                            content = @Content(schema = @Schema(implementation = AssetResponse.class))),
                    @ApiResponse(responseCode = "400", description = "Dados inválidos",
                            content = @Content),
                    @ApiResponse(responseCode = "404", description = "Pessoa não encontrada",
                            content = @Content)
            }
    )
    @PostMapping
    public ResponseEntity<AssetResponse> create(
            @Valid @RequestBody AssetRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(assetService.create(request));
    }

    @Operation(
            summary = "Editar ativo",
            description = "Edita um ativo cadastrado manualmente. Ativo sincronizado pela Pluggy não pode ser editado.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Ativo atualizado com sucesso",
                            content = @Content(schema = @Schema(implementation = AssetResponse.class))),
                    @ApiResponse(responseCode = "400", description = "Dados inválidos",
                            content = @Content),
                    @ApiResponse(responseCode = "404", description = "Ativo ou pessoa não encontrada",
                            content = @Content),
                    @ApiResponse(responseCode = "409", description = "Ativo sincronizado pela Pluggy",
                            content = @Content)
            }
    )
    @PutMapping("/{id}")
    public ResponseEntity<AssetResponse> update(
            @Parameter(description = "ID do ativo") @PathVariable UUID id,
            @Valid @RequestBody AssetRequest request) {
        return ResponseEntity.ok(assetService.update(id, request));
    }

    @Operation(
            summary = "Ligar ativos a uma caixinha",
            description = "Liga os ativos à caixinha; com `goalId` nulo, marca como fora de caixinhas. " +
                    "Vale para ativos manuais e da Pluggy. É tudo ou nada.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Ligações salvas com sucesso"),
                    @ApiResponse(responseCode = "400", description = "Lista vazia ou inválida",
                            content = @Content),
                    @ApiResponse(responseCode = "404", description = "Ativo ou caixinha não encontrada",
                            content = @Content),
                    @ApiResponse(responseCode = "409", description = "Caixinha já concluída",
                            content = @Content)
            }
    )
    @PutMapping("/goal")
    public ResponseEntity<Void> assignGoal(@Valid @RequestBody AssetGoalRequest request) {
        assetService.assignGoal(request);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Excluir ativo",
            description = "Exclui um ativo cadastrado manualmente. Ativo sincronizado pela Pluggy não pode ser excluído.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Ativo excluído com sucesso"),
                    @ApiResponse(responseCode = "404", description = "Ativo não encontrado",
                            content = @Content),
                    @ApiResponse(responseCode = "409", description = "Ativo sincronizado pela Pluggy",
                            content = @Content)
            }
    )
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @Parameter(description = "ID do ativo") @PathVariable UUID id) {
        assetService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Sincronizar com a Pluggy",
            description = """
                    Busca na Pluggy (Open Finance) os investimentos e contas de cada conexão configurada \
                    em `PLUGGY_ITEM_IDS` e substitui, conexão a conexão, os ativos `source=PLUGGY` dela. \
                    Ativos manuais nunca são tocados. Também roda todo dia às 07h (America/Sao_Paulo).

                    `connections` traz uma entrada por conexão, na ordem da configuração. Uma conexão \
                    `FAILED` mantém os ativos da sincronização anterior e traz em `error` um código curto \
                    (o `code` da Pluggy, `PERSON_NOT_FOUND` ou `PLUGGY_UNAVAILABLE`). `ignored` lista as \
                    posições não gravadas: `WITHDRAWN` (resgatada), `ZERO_BALANCE`, `STALE` (data de valor \
                    com mais de 30 dias) e `CREDIT_ACCOUNT` (cartão).""",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Sincronização executada (ver `status` de cada conexão)"),
                    @ApiResponse(responseCode = "409", description = "Integração não configurada ou sincronização já em andamento",
                            content = @Content)
            }
    )
    @PostMapping("/sync")
    public ResponseEntity<AssetSyncResponse> sync() {
        return ResponseEntity.ok(pluggySyncService.sync());
    }

    @Operation(
            summary = "Estado das conexões com a Pluggy",
            description = """
                    Uma entrada por conexão configurada, na mesma ordem da sincronização. Conexão nunca \
                    sincronizada vem com `lastAttemptAt`, `lastSuccessAt` e `lastError` nulos; `lastError` \
                    volta a nulo quando a tentativa seguinte dá certo. Sem configuração, lista vazia.""",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
            }
    )
    @GetMapping("/connections")
    public ResponseEntity<List<PluggyConnectionResponse>> getConnections() {
        return ResponseEntity.ok(pluggySyncService.getConnections());
    }
}
