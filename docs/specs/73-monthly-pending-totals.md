# Monthly summary: compute pending totals from pending transactions

Issue: https://github.com/BrininhoBru/aque-backend/issues/73

## Problem Statement

O Dashboard mostra "Despesas pendentes" menor do que o que realmente falta pagar quando alguma conta foi
paga acima do previsto. O contrário também acontece: conta paga por menos deixa um pendente que não
existe. Um mês com tudo pago pode mostrar valor negativo. Para o mesmo mês, Metas mostra outro número, e
não sei em qual confiar.

## Solution

"Pendente" passa a ser a soma do valor previsto das contas que ainda não foram pagas. Mês todo pago mostra
zero, e o Dashboard concorda com Metas.

## User Stories

1. Como pessoa da casa, quero que "Despesas pendentes" seja o que ainda falta pagar, para me planejar.
2. Como pessoa da casa, quero que um mês todo pago mostre zero, para saber que está fechado.
3. Como pessoa da casa, quero que pagar uma conta acima do previsto não diminua o pendente das outras.
4. Como pessoa da casa, quero que pagar uma conta abaixo do previsto não deixe um pendente que não existe.
5. Como pessoa da casa, quero que Dashboard e Metas mostrem o mesmo pendente para o mês atual.
6. Como pessoa da casa, quero que um mês sem lançamentos mostre zero.
7. Como pessoa da casa, quero que receitas a receber sigam a mesma regra, para os números serem coerentes.
8. Como quem hospeda o aque, quero atualizar o backend sem precisar atualizar o web junto.

## Implementation Decisions

- O resumo mensal usa a soma dos lançamentos pendentes que o cálculo de Metas já usa, para despesas e
  para receitas. Hoje ele subtrai o total pago do total previsto.
- Um lançamento marcado como pago está quitado, mesmo que o valor pago seja menor que o previsto. É a
  regra que o status já segue no sistema.
- Saldos, totais previstos, totais pagos e atrasados não mudam.
- Os campos da resposta continuam os mesmos; muda só o valor dos dois totais pendentes. Sem migration e
  sem mudança no web.

## Testing Decisions

- Um bom teste cria lançamentos e confere o resumo devolvido pela API, sem saber como foi calculado.
- **Ponto de teste:** a API do Dashboard em teste de integração com Postgres real, como o teste atual de
  atrasados; nenhum ponto novo.
- Casos: conta paga acima do previsto com outra pendente; conta paga abaixo do previsto; mês todo pago;
  o mesmo para receita.
- O teste unitário atual do resumo simula os totais e precisa simular também a soma dos pendentes.

## Out of Scope

- Pagamento parcial.
- Mostrar a diferença entre previsto e pago (redesign, BrininhoBru/aque-web#91).
- O total de "Atrasado", que soma todos os meses por decisão registrada em teste. O redesign cuida de como
  ele é apresentado.

## Further Notes

Pode ser publicada em qualquer ordem em relação às specs do web. Nos dados fictícios de demonstração, o
Dashboard mostra R$ 2.129,65 e Metas R$ 2.159,40 para o mesmo mês; o segundo é o correto.

