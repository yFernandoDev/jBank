# jBank

API REST de um sistema bancário simplificado, desenvolvida com Spring Boot como projeto de estudo. Permite criar carteiras (contas), realizar depósitos, transferências entre carteiras e consultar extrato paginado.

## Tecnologias

- **Java 21**
- **Spring Boot 4.1.0**
  - Spring Web MVC
  - Spring Data JPA
  - Spring Validation
- **MySQL** (via `mysql-connector-j`)
- **Hibernate** como provedor JPA
- **Docker Compose** para subir o banco de dados
- **Maven** (com wrapper `mvnw`)

## Arquitetura

```
controller/       -> Endpoints REST e DTOs de entrada/saída
service/          -> Regras de negócio
repository/        -> Acesso a dados (Spring Data JPA + queries nativas)
entities/          -> Entidades JPA (Wallet, Deposit, Transfer)
exception/         -> Exceções de negócio e handler global (RFC 7807 / ProblemDetail)
filter/            -> Filtro de captura de IP do cliente
interceptors/       -> Interceptor de auditoria de requisições
```

### Filter vs Interceptor

- **`IpFilter`**: roda antes do `DispatcherServlet`, captura o IP do cliente e o disponibiliza como atributo da requisição (`x-user-ip`), usado para registrar o IP de origem em cada depósito.
- **`AuditInterceptor`**: roda dentro do ciclo do Spring MVC e loga, em cada requisição, o método HTTP, a URL, o status de resposta e o IP do cliente.

## Modelo de dados

| Tabela          | Descrição                                  |
|-----------------|---------------------------------------------|
| `tb_wallets`    | Carteiras (contas) dos usuários             |
| `tb_deposits`   | Depósitos realizados em uma carteira        |
| `tb_transfers`  | Transferências entre carteiras              |

Todas as chaves primárias são `UUID`. O saldo da carteira (`Wallet`) usa controle de concorrência otimista via `@Version`.

## Como executar

### 1. Subir o banco de dados

```bash
docker compose -f docker/docker-compose.yml up -d
```

Isso sobe um container MySQL (`jBank`) na porta `3306`, com o banco `jbankdb` e usuário `jbank`/`secret`.

### 2. Rodar a aplicação

```bash
./mvnw spring-boot:run
```

A API sobe em `http://localhost:8080`. O schema é criado/atualizado automaticamente pelo Hibernate (`spring.jpa.hibernate.ddl-auto=update`).

## Endpoints

### Carteiras (`/wallets`)

#### Criar carteira
```
POST /wallets
```
**Body:**
```json
{
  "cpf": "753.846.110-81",
  "email": "teste@gmail.com",
  "name": "Fulano da Silva"
}
```
- `cpf`: obrigatório, deve ser um CPF válido
- `email`: obrigatório, deve ser um e-mail válido
- `name`: obrigatório

**Resposta:** `201 Created`, com header `Location` apontando para o recurso criado.
**Erros:**
- `422 Unprocessable Entity` — CPF ou e-mail já cadastrado

---

#### Excluir carteira
```
DELETE /wallets/{walletId}
```
**Resposta:**
- `204 No Content` — carteira removida
- `404 Not Found` — carteira não encontrada

**Erros:**
- `422 Unprocessable Entity` — saldo da carteira diferente de zero (não é permitido excluir carteira com saldo)

---

#### Depositar dinheiro
```
POST /wallets/{walletId}/deposits
```
**Body:**
```json
{
  "value": 100.00
}
```
- `value`: obrigatório, valor mínimo de `10.00`

**Resposta:** `200 OK`
**Erros:**
- `404 Not Found` — carteira não encontrada
- `400 Bad Request` — valor inválido (abaixo do mínimo, nulo, etc.)

O IP de origem da requisição é registrado automaticamente no depósito (capturado pelo `IpFilter`).

---

#### Consultar extrato
```
GET /wallets/{walletId}/statements?page=0&pageSize=10
```
- `page`: opcional, padrão `0`
- `pageSize`: opcional, padrão `10`

**Resposta:** `200 OK`
```json
{
  "wallet": {
    "walletId": "dc67982b-4f3e-42ab-9a9f-5bf75bab99ba",
    "cpf": "753.846.110-81",
    "name": "Fulano da Silva",
    "email": "teste@gmail.com",
    "balance": 4560.00
  },
  "statements": [
    {
      "statementId": "5c9b...",
      "type": "deposit",
      "literal": "money deposit",
      "value": 100.00,
      "datetime": "2026-07-27T19:14:39",
      "operation": "CREDIT"
    },
    {
      "statementId": "8a1f...",
      "type": "transfer",
      "literal": "money sent to <walletId>",
      "value": 50.00,
      "datetime": "2026-07-27T19:20:00",
      "operation": "DEBIT"
    }
  ],
  "pagination": {
    "page": 0,
    "pageSize": 10,
    "totalElements": 19,
    "totalPages": 2
  }
}
```
O extrato combina depósitos e transferências (enviadas/recebidas) em uma única linha do tempo, ordenado por data decrescente.

**Erros:**
- `404 Not Found` — carteira não encontrada
- `400 Bad Request` — `walletId` com formato de UUID inválido

---

### Transferências (`/transfers`)

#### Realizar transferência
```
POST /transfers
```
**Body:**
```json
{
  "sender": "dc67982b-4f3e-42ab-9a9f-5bf75bab99ba",
  "receiver": "5d5f4487-d746-4fe0-be45-4ec88b2be289",
  "value": 50.00
}
```
- `sender`: obrigatório, UUID da carteira de origem
- `receiver`: obrigatório, UUID da carteira de destino
- `value`: obrigatório, valor mínimo de `0.01`

**Resposta:** `200 OK`
**Erros:**
- `404 Not Found` — carteira de origem ou destino não encontrada
- `422 Unprocessable Entity` — saldo insuficiente na carteira de origem

## Tratamento de erros

Todos os erros de negócio seguem o padrão **RFC 7807 (`ProblemDetail`)**, centralizados no `GlobalExceptionHandler`:

```json
{
  "type": "about:blank",
  "title": "Wallet not found",
  "status": 404,
  "detail": "there is no wallet with this id",
  "instance": "/wallets/{walletId}/statements"
}
```

| Situação                                         | Status | Título                        |
|--------------------------------------------------|--------|--------------------------------|
| CPF/e-mail já cadastrado                          | 422    | Wallet Data already exists     |
| Carteira não encontrada                           | 404    | Wallet not found               |
| Exclusão de carteira com saldo                    | 422    | You cannot delete this wallet  |
| Saldo insuficiente na transferência               | 422    | Transfer not allowed           |
| Cenário de extrato inválido                       | 500    | Invalid statement scenario     |
| Validação de corpo da requisição (`@Valid`)       | 400    | Invalid request parameters     |
| Parâmetro de URL com tipo inválido (ex: UUID)     | 400    | Invalid parameter type         |

## Melhorias futuras

- Autenticação/autorização (ex: JWT)
- Testes automatizados (unitários e de integração)
- Documentação interativa (OpenAPI/Swagger)
