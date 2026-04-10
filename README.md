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

- Java 17+
- Maven 3.8+
- LibreOffice instalado *(apenas se quiser gerar PDF)*

### Instalar LibreOffice

**Linux (Ubuntu/Debian):**
```bash
sudo apt-get update && sudo apt-get install -y libreoffice
# Caminho: /usr/lib/libreoffice
```

**Windows:**
```
https://www.libreoffice.org/download/download/
Caminho típico: C:\Program Files\LibreOffice
```

---

## Compilar

```bash
cd doc-engine-test
mvn clean package -q
```

Gera: `target/document-engine-test-1.0.0.jar`

---

## Executar

### Modo 1 — Apenas DOCX (sem LibreOffice)
```bash
java -jar target/document-engine-test-1.0.0.jar
```
Gera: `output_extracto.docx` no directório actual.

### Modo 2 — DOCX + PDF (com LibreOffice)

**Linux:**
```bash
java -jar target/document-engine-test-1.0.0.jar /usr/lib/libreoffice
```

**Windows:**
```cmd
java -jar target\document-engine-test-1.0.0.jar "C:\Program Files\LibreOffice"
```

Gera: `output_extracto.docx` e `output_extracto.pdf`.

---

## Como adicionar um novo tipo de documento

1. Criar o template `.docx` com os placeholders `${campo}` e colocar em `resources/templates/`
2. Criar o modelo de dados (ex: `PropostaCredito.java`)
3. Criar o serviço (ex: `PropostaCreditoService.java`) que faz o mapeamento modelo → Map
4. **Não alterar** `DocxTemplateProcessor` nem `LibreOfficeConverter`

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
  [opcional] LibreOfficeConverter.converter()
        │
        ▼
  output_extracto.docx / output_extracto.pdf
```
