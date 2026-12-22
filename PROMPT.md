Vamos construir o projeto Ledger com Conciliação completo: um ledger de partidas
dobradas que continua com o saldo certo quando a integração Pix falha, usando um
provedor simulado. Java 21, Spring Boot 4, PostgreSQL, Flyway e Maven.

Antes de tudo, leia AGENTS.md e docs/plano.md. O plano é a especificação e o
AGENTS.md define como trabalhar. Se os dois ou este pedido se contradisserem,
pare e me pergunte.

Este é meu projeto de portfólio e preciso defender cada decisão em entrevista.

Etapas, nesta ordem:
M0 - projeto (com.luisfelipe, ledger-conciliacao, pacote com.luisfelipe.ledger),
     Docker Compose, Spotless, Testcontainers e CI
M1 - migration V1 e testes das constraints
M2 - contas e depósito como caso de uso interno
M3 - transferências: primeiro sem trava e com o teste das 50 falhando, depois a correção
M4 - idempotência
M5 - cobranças, webhook Pix com HMAC, repetição e retomada de eventos pendentes
M6 - conciliação, resolução das divergências e simulador
M7 - devoluções parciais e fora de ordem
M8 - estorno, extrato paginado, health, logs com correlação, teste de carga com k6,
     README, ADRs e OpenAPI

Em cada etapa:
1. Mostre o plano: arquivos, decisões, alternativa descartada e dúvidas. Espere meu OK.
2. Implemente somente essa etapa, com os testes.
3. Rode ./mvnw verify e mostre o resultado real. Se algo falhar, diga e corrija.
4. Explique o que foi feito em linguagem simples e me faça 3 perguntas de
   entrevista sobre a etapa. Espere minhas respostas e corrija o que eu errar.
5. Sugira a mensagem de commit e pare.

O projeto só está pronto quando:
- um comando sobe a aplicação e o banco;
- todos os cenários de teste do plano passam no CI;
- um pagamento perdido é recuperado pela conciliação uma única vez;
- o README explica o problema, como rodar, as decisões e as limitações;
- o resultado real do k6 está publicado, com a máquina usada.

Não invente resultados de teste ou de desempenho. Comece mostrando o plano da M0.
