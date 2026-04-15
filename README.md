# BNI Document Engine — Projecto de Teste

Projecto standalone (sem Spring) para testar a geração de documentos DOCX/PDF
a partir de templates Word com campos estáticos, tabelas variáveis e rodapé.

---

## Estrutura

```
doc-engine-test/
├── pom.xml
├── README.md
└── src/main/
    ├── java/mz/co/bni/document/
    │   ├── Main.java                        ← Ponto de entrada
    │   ├── model/
    │   │   └── ExtractoDocumento.java       ← Modelo de dados
    │   ├── engine/
    │   │   ├── DocxTemplateProcessor.java   ← Motor de templates (genérico)
    │   │   └── LibreOfficeConverter.java    ← Conversor DOCX→PDF
    │   └── service/
    │       └── ExtractoService.java         ← Orquestração + mapeamento
    └── resources/
        └── templates/
            └── extracto_template_bni.docx   ← Template Word
```

---

## Pré-requisitos

- Java 1.8+
- Maven 3.8+

---

## Compilar

```bash
cd doc-engine-test
mvn clean package -q
```

Gera: `target/document-engine-test-1.0.0.jar`

---

## Executar

### 
---

## Como adicionar um novo tipo de documento

1. Criar o template `.docx` com os placeholders `${campo}` e colocar em `resources/templates/`
2. Criar o modelo de dados (ex: `PropostaCredito.java`)
3. Criar o serviço (ex: `PropostaCreditoService.java`) que faz o mapeamento modelo → Map
4. **Não alterar** `DocxTemplateProcessor` 
### Convenção de placeholders no template

| Tipo                | Sintaxe no Word           | Exemplo                    |
|---------------------|---------------------------|----------------------------|
| Campo estático      | `${nomeCampo}`            | `${nomeCliente}`           |
| Coluna de tabela    | `${prefixo.nomeCampo}`    | `${movimento.descricao}`   |
| Data de geração     | `${dataGeracao}`          | gerado pelo serviço        |
| Paginação           | Campo nativo Word         | `Página X de Y` (automático) |

---

## Arquitectura

```
Template .docx (equipa de design)
        │
        ▼
ExtractoService.gerarDocx()
  ├── construirCampos()          → Map<String, String>
  └── construirLinhasMovimentos() → List<Map<String, String>>
        │
        ▼
DocxTemplateProcessor.processar()
  ├── processarTabelaVariavel()  → detecta linha-modelo, replica N vezes
  ├── substituirEmNos()          → ${campo} → valor (corpo)
  └── substituirNoRodape()       → ${campo} → valor (rodapé)
        │
        ▼
  [opcional] converter()
        │
        ▼
  output_extracto.docx / output_extracto.pdf
```
