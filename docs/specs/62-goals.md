# Metas: caixinhas ligadas aos investimentos

- **Issue:** #62 — https://github.com/BrininhoBru/aque-backend/issues/62
- **Status:** In progress
- **Repo:** BrininhoBru/aque-backend
- **Par:** BrininhoBru/aque-web#83 — mesma seção "Contrato de API"

## Problem Statement

Eu guardo dinheiro no banco pensando em coisas concretas (uma reserva, pintar a casa, um PS5), mas
o aque só mostra o patrimônio como uma lista de ativos. Quando o banco manda os dados, o nome que
dei ao cofrinho não vem: chegam vários investimentos com o mesmo nome genérico. Não sei, olhando o
aque, quanto já tenho para cada objetivo, quanto falta, nem quanto do que sobrou no mês ainda posso
guardar. E não quero ficar digitando saldo toda hora para descobrir.

## Solution

Uma tela **Metas**, com **caixinhas**. Cada caixinha tem nome e, se eu quiser, valor alvo e data. Eu
ligo os investimentos que já existem no aque às caixinhas, e o saldo de cada uma passa a ser a soma
desses investimentos: rendimento e resgate entram sozinhos a cada sincronização.

Todo investimento novo aparece num aviso único ("2 investimentos novos sem caixinha"), onde escolho a
caixinha ou digo que não é de nenhuma. No topo, a tela mostra quanto ainda está livre para guardar no
mês. Nada disso move dinheiro: depósito e resgate continuam sendo feitos no app do banco.

Funciona com qualquer banco e também sem a Pluggy, usando ativos cadastrados à mão.

## User Stories

**Caixinhas**
1. Como pessoa da casa, quero criar uma caixinha com nome, valor alvo e data, para acompanhar um objetivo.
2. Como pessoa da casa, quero criar uma caixinha sem valor alvo, para representar uma reserva que não tem fim.
3. Como pessoa da casa, quero criar uma caixinha sem data, para objetivos sem prazo.
4. Como pessoa da casa, quero editar nome, valor e data, para corrigir ou mudar de ideia.
5. Como pessoa da casa, quero ordenar as caixinhas por prioridade, para ver primeiro o que importa mais.
6. Como pessoa da casa, quero excluir uma caixinha criada por engano, sem perder os investimentos ligados a ela.
7. Como pessoa da casa, quero ver quanto tenho, quanto falta e o percentual de cada caixinha, para saber se estou perto.
8. Como pessoa da casa, quero ver quanto guardar por mês até a data, para saber se o plano cabe no orçamento.
9. Como pessoa da casa, quero ser avisado quando o prazo passou, para rever a data.
10. Como pessoa da casa, quero que todas as caixinhas sejam da casa, sem dono, porque o orçamento é conjunto.

**Investimentos**

11. Como pessoa da casa, quero ligar vários investimentos de uma vez a uma caixinha, para montar a reserva que já tenho.
12. Como pessoa da casa, quero ser avisado de todo investimento novo, de qualquer banco ou tipo, para decidir a que caixinha ele pertence.
13. Como pessoa da casa, quero um aviso só, com a contagem, para não ser interrompido por item.
14. Como pessoa da casa, quero dizer que um investimento não é de caixinha, para não ser perguntado de novo.
15. Como pessoa da casa, quero marcar todos os novos como fora de caixinhas, para resolver de uma vez ao conectar um banco.
16. Como pessoa da casa, quero trocar a caixinha de um investimento já ligado, para corrigir um erro.
17. Como pessoa da casa, quero que minhas escolhas sobrevivam às sincronizações, para não refazer o trabalho.
18. Como pessoa da casa, quero que o saldo acompanhe o rendimento e os resgates, para não digitar valores.
19. Como pessoa da casa, quero que os investimentos que já tenho no dia da atualização não gerem aviso, para começar com a tela limpa.
20. Como quem hospeda o aque sem Pluggy, quero ligar um ativo manual a uma caixinha, para usar as metas do mesmo jeito.

**Mês**

21. Como pessoa da casa, quero ver quanto sobrou até agora (recebido menos pago), para saber quanto posso guardar.
22. Como pessoa da casa, quero que esse número acompanhe cada conta que pago, para guardar em qualquer dia do mês.
23. Como pessoa da casa, quero ver descontado o que já guardei no mês e as contas pendentes, para não guardar dinheiro que vai fazer falta.
24. Como pessoa da casa, quero ver o valor negativo quando for o caso, para perceber que passei do ponto.

**Conclusão**

25. Como pessoa da casa, quero concluir uma meta quando comprei o que queria, para liberar o que estava reservado.
26. Como pessoa da casa, quero ver as metas concluídas num histórico, para lembrar o que já conquistamos.
27. Como pessoa da casa, quero confirmar antes de concluir ou excluir, para não fazer isso sem querer.

**Tela**

28. Como pessoa da casa, quero abrir Metas pelo menu lateral e pela paleta de comandos, como as outras telas.
29. Como pessoa da casa, quero uma tela vazia que explique o primeiro passo, para saber por onde começar.
30. Como pessoa que usa teclado ou leitor de tela, quero ordenar, ligar e concluir sem mouse, para usar a tela inteira.
31. Como pessoa da casa, quero que a tela siga o tema claro e escuro, como o resto do aque.

## Implementation Decisions

### Modelo

- Domínio novo `goal` no backend, no mesmo formato dos demais. Na interface o termo é **caixinha**; no
  código, `Goal`.
- `goals`: nome, valor alvo (opcional), data alvo (opcional), posição e data e hora de conclusão (nula = ativa); a API expõe só a data.
- `assets` ganha o identificador da Pluggy (investimento ou conta) e o valor original aplicado. Ambos
  nulos em ativo manual; nenhum dos dois é exposto na API.
- A ligação fica numa tabela própria, sem FK para `assets`, porque a sincronização apaga e recria essas
  linhas. A chave é o identificador da Pluggy ou, em ativo manual, o `id` do ativo.

  | Linha de ligação | Estado do ativo |
  |---|---|
  | não existe | `PENDING`: novo, aparece no aviso |
  | existe, com caixinha | `LINKED` |
  | existe, sem caixinha | `DISMISSED`: "não é de caixinha" |

- Um ativo pertence a no máximo uma caixinha.
- Um investimento que some da resposta (resgatado, desatualizado) deixa de somar, mas a ligação fica: se
  voltar, volta na mesma caixinha.
- Excluir um ativo manual apaga a ligação. Excluir ou concluir uma caixinha apaga as ligações dela, e os
  ativos que ainda existem voltam a `PENDING`.
- Migration só aditiva, compatível com a versão anterior do backend.

### Início sem avisos

- A migration das ligações marca como `DISMISSED` todos os ativos existentes: os manuais pelo `id` e os da
  Pluggy pelo identificador já gravado (aque-backend#63, publicado antes). Não há regra especial na
  sincronização.
- Ativo da Pluggy ainda sem identificador nesse momento aparece como `PENDING`.
- Banco conectado depois disso, ou instalação nova: tudo aparece no aviso, com "Nenhum é de caixinha"
  para dispensar de uma vez.

### Cálculos (no backend)

- **Guardado na caixinha:** soma do valor atual dos ativos ligados.
- **Falta:** alvo menos guardado, no mínimo zero.
- **Por mês:** falta dividida pelos meses entre o mês atual e o da data alvo (mínimo 1), arredondada para
  cima nos centavos. Nula sem alvo, sem data ou com a data vencida. Não projeta rendimento.
- **Mês corrente**, no fuso America/Sao_Paulo:
  - sobrou = receitas pagas − despesas pagas (o mesmo saldo pago do dashboard);
  - pendente = soma do valor previsto das despesas `PENDENTE` do mês;
  - já guardado = soma do valor original (ou do atual, se faltar) dos ativos `LINKED` com data de compra no mês;
  - livre para guardar = sobrou − já guardado − pendente. Pode ser negativo.

### Contrato de API

> Idêntico nas duas specs. Divergência é bug de spec: pare e reporte.

Todas as rotas exigem JWT. Valores monetários são números JSON; datas, `YYYY-MM-DD`.

`Asset` ganha dois campos:

```json
{ "goalStatus": "PENDING | LINKED | DISMISSED", "goalId": "uuid | null" }
```

`Goal`:

```json
{
  "id": "uuid",
  "name": "string",
  "targetAmount": 4000.00,
  "targetDate": "2027-06-30 | null",
  "savedAmount": 1500.00,
  "remainingAmount": 2500.00,
  "monthlyAmount": 416.67,
  "completedAt": "2026-10-15 | null"
}
```

`targetAmount`, `remainingAmount` e `monthlyAmount` podem ser `null`.

| Rota | Corpo | Resposta |
|---|---|---|
| `GET /goals` | | `200`, ativas por posição e depois concluídas, da mais recente para a mais antiga |
| `POST /goals` | `name`, `targetAmount`, `targetDate` | `201`, no fim da ordem |
| `PUT /goals/{id}` | igual ao `POST` | `200` |
| `DELETE /goals/{id}` | | `204` |
| `PUT /goals/order` | `{ "goalIds": [] }`, com todas as ativas | `204` |
| `POST /goals/{id}/complete` | | `200` |
| `GET /goals/availability` | | `200`, abaixo |
| `PUT /assets/goal` | `{ "assetIds": [], "goalId": "uuid \| null" }` | `204` |

```json
{ "year": 2026, "month": 12, "leftover": 1600.00, "saved": 700.00, "pendingExpenses": 500.00, "available": 400.00 }
```

- `PUT /assets/goal` com `goalId` nulo marca como `DISMISSED`. É tudo ou nada.
- `400`: nome vazio, valor alvo menor ou igual a zero, lista vazia ou ordem que não traz exatamente as ativas.
- `404`: caixinha ou ativo inexistente. O `id` de um ativo da Pluggy muda a cada sincronização; a mensagem
  pede para atualizar a página.
- `409`: editar, concluir ou ligar ativos a uma caixinha já concluída.

### Tela

- Rota própria, com item no menu lateral e na paleta de comandos, usando os estilos existentes.
- De cima para baixo: livre para guardar no mês; aviso de investimentos novos (só quando houver); caixinhas
  ativas; concluídas.
- Caixinhas sem valor alvo vêm primeiro, sem barra e sem número de prioridade.
- Cada item do aviso mostra valor, nome, instituição e data de compra, com a escolha da caixinha e "Não é de caixinha".
- Cada caixinha tem ações para editar, escolher investimentos, subir, descer, concluir e excluir.
- "Escolher investimentos" lista todos os ativos com seleção múltipla e mostra a que caixinha cada um pertence.
- O percentual é arredondado para baixo e limitado a 100%, para não mostrar 100% antes da hora.
- A tela de Patrimônio não muda.

## Testing Decisions

- Bom teste aqui verifica o que se vê de fora: resposta HTTP no backend, texto e requisições na tela. Não
  verifica tabela, método interno nem signal.
- **Backend, um ponto só: a API HTTP**, com Postgres real e apenas o cliente da Pluggy simulado. A
  sincronização é disparada pela própria rota. Segue os testes atuais de ativos e de sincronização.
- **Web, um ponto só: o componente da tela**, com as respostas HTTP simuladas. Segue o teste atual da tela
  de Patrimônio, incluindo o service real.
- O fluxo de "início sem avisos" precisa de um teste da migration, como já existe para as anteriores.
- Casos que não podem faltar:
  - a ligação sobrevive a duas sincronizações, e o saldo acompanha o novo valor;
  - dois investimentos com o mesmo nome ficam em caixinhas diferentes;
  - investimento novo vira `PENDING`; dispensado não volta a aparecer;
  - investimento some e volta na mesma caixinha;
  - ativo manual funciona sem Pluggy configurada;
  - concluir e excluir devolvem os ativos ao aviso;
  - um `id` inválido na lista não altera nenhum dos outros;
  - livre para guardar negativo; mês sem transações; data alvo vencida; meta ultrapassada.

## Out of Scope

- Mover dinheiro, criar cofrinho no banco ou ler o nome dele.
- Dividir um investimento entre caixinhas; escolher a caixinha automaticamente; filtrar avisos por banco ou tipo.
- Metas por pessoa; reserva em meses de despesa; lista de itens; link de produto; ícones.
- Rendimento projetado, simulador e histórico de evolução.
- Lançar a despesa ao concluir; reabrir uma meta concluída.
- Religar investimentos automaticamente se o identificador mudar ao reconectar o banco.
- Primeiro acesso, licença e instalação genérica para abrir o projeto.

## Further Notes

- Num teste com dados reais, os identificadores da Pluggy ficaram iguais por seis dias, com os valores
  atualizados. Não se sabe se mudam ao reconectar o banco. Se mudarem, os investimentos aparecem no aviso
  como novos e precisam ser religados: nada é ligado à caixinha errada.
- A Pluggy pode levar alguns dias para refletir o app do banco.
- "Já guardado" é uma estimativa: não enxerga resgates feitos no mês nem ativos manuais, que não têm data de compra.
- O backend precisa ser publicado antes do web. Os campos novos não quebram o web atual.
- Concluir, excluir ou dispensar um investimento comprado no mês aumenta o livre para guardar, por
  decisão: ele deixa de contar como já guardado.
- Em caixinhas concluídas, `savedAmount`, `remainingAmount` e `monthlyAmount` não têm significado.
