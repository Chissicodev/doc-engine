# BNI Document Engine

Motor genérico de geração de documentos DOCX/PDF a partir de templates Word
com campos estáticos, tabelas variáveis, imagens e encriptação de templates.

---

## Estrutura do Projecto

```
doc-engine-test/
├── pom.xml
├── README.md
└── src/
    ├── main/
    │   ├── java/mz/co/bni/document/
    │   │   ├── api/                          ← API pública (opcional)
    │   │   ├── config/                       ← Configuração e utilitários
    │   │   │   ├── DocumentEngineConfig.java ← Configuração centralizada
    │   │   │   ├── TemplateEncriptador.java  ← CLI para encriptar templates
    │   │   │   └── ConvertOutPDFviaXSLFO.java← Alternativa PDF via Apache FOP
    │   │   ├── engine/                       ← Motor principal
    │   │   │   ├── DocumentoEngine.java      ← Engine genérico (API unificada)
    │   │   │   ├── DocumentoRequest.java     ← Contentor de dados
    │   │   │   ├── DocxTemplateProcessor.java← Processamento DOCX
    │   │   │   ├── ImageReplacer.java        ← Substituição de imagens
    │   │   │   ├── LibreOfficeConverter.java ← Conversor DOCX→PDF
    │   │   │   └── TemplateCrypto.java       ← Encriptação AES-256-GCM
    │   │   ├── model/                        ← Modelos de domínio
    │   │   │   └── ExtractoDocumento.java    ← Exemplo: Extracto bancário
    │   │   ├── service/                      ← Serviços de aplicação
    │   │   │   └── ExtractoService.java      ← Serviço de extractos
    │   │   ├── Main.java                     ← Demonstração
    │   │   └── TabelaDocumento.java          ← Helper para tabelas
    │   └── resources/
    │       ├── templates/                    ← Templates DOCX/DOCX.enc
    │       └── images/                       ← Imagens (logos, assinaturas)
    └── test/
        └── java/mz/co/bni/document/
            ├── DocumentoEngineTest.java      ← Testes do engine
            └── config/
                └── DocumentEngineConfigTest.java ← Testes de configuração
```

---

## Funcionalidades

### 1. Processamento de Templates DOCX
- Substituição de campos estáticos: `${nomeCliente}` → valor
- Tabelas dinâmicas: `${movimento.data}`, `${movimento.descricao}`
- Substituição de imagens por altText: `IMAGE_LOGO_BANCO`
- Fusão automática de runs fragmentados pelo Word

### 2. Encriptação de Templates
- AES-256-GCM para proteger templates sensíveis
- Templates encriptados (.docx.enc) ilegíveis fora da aplicação
- Desencriptação em memória — nunca toca o disco

### 3. Conversão PDF
- Integração com LibreOffice (instalado ou portable)
- Timeout configurável
- Directórios temporários isolados por conversão

### 4. Configuração Flexível
- Via variáveis de ambiente
- Via builder programático
- Suporte a múltiplos ambientes (dev, prod)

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
