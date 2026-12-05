# 🚀 Codebase Intelligence

An AI-powered **Codebase Q&A Assistant** that enables developers to interact with any GitHub repository using natural language. Simply provide a GitHub repository URL, index the project, and ask questions about the codebase. The assistant retrieves the most relevant code snippets using semantic search and generates precise answers with **file and line citations**, making it easy to understand unfamiliar projects.

🌐 **Live Demo:** https://codebase-qa-assistant-ugll.onrender.com

---

## ✨ Features

- 📂 Index any public GitHub repository
- 🤖 AI-powered natural language code search
- 📖 Accurate answers with file & line citations
- 🔍 Semantic retrieval using vector embeddings
- 📊 Repository evaluation benchmark
- 📈 Confidence score for every response
- 📑 Relevant code chunk inspection
- 🔄 Re-index repositories anytime
- ⚡ Modern and responsive user interface
- 🧠 Syntax-aware code retrieval

---

## 🛠 Tech Stack

### Frontend
- React
- Vite
- Tailwind CSS

### Backend
- Java
- Spring Boot

### AI & Retrieval
- Google Gemini API
- Vector Embeddings
- Retrieval-Augmented Generation (RAG)

### Vector Database
- ChromaDB

### Deployment
- Render

---

## 🏗 How It Works

```text
GitHub Repository
        │
        ▼
Repository Indexing
        │
        ▼
Code Chunking
        │
        ▼
Embedding Generation
        │
        ▼
Vector Database
        │
        ▼
Semantic Retrieval
        │
        ▼
Google Gemini
        │
        ▼
Answer + File & Line Citations
```

---

## 📂 Project Structure

```text
Codebase-Assistant
│
├── frontend/           # React frontend
├── backend-java/       # Spring Boot backend
├── chroma_db/          # Vector database
├── uploads/            # Repository storage
└── README.md
```

---

## 🚀 Getting Started

### Clone the Repository

```bash
git clone https://github.com/nishancshetty/Codebase-Assistant.git

cd Codebase-Assistant
```

---

## ⚙ Backend Setup

```bash
cd backend-java

mvn spring-boot:run
```

---

## 💻 Frontend Setup

```bash
cd frontend

npm install

npm run dev
```

---

## 🌐 Usage

1. Open the application.
2. Paste a public GitHub repository URL.
3. Click **Ingest** to index the repository.
4. Wait for indexing to complete.
5. Ask questions about the repository in plain English.
6. Receive AI-generated answers with file and line citations.
7. Run the Evaluation Suite to benchmark retrieval quality.

---

## 💬 Example Questions

- Where is user authentication implemented?
- How is configuration loaded?
- Where is the database connection defined?
- Explain the request validation flow.
- Which API handles repository indexing?
- Where are environment variables used?

---

## 🎯 Evaluation Suite

The project includes a built-in evaluation module that automatically tests the retrieval pipeline against predefined benchmark questions.

It helps verify:

- Citation accuracy
- Relevant file retrieval
- Keyword matching
- Retrieval confidence
- Overall benchmark score

---

## 🔮 Future Improvements

- Multi-repository support
- Conversation history
- GitHub OAuth authentication
- Repository comparison
- Team workspaces
- Export answers as PDF
- Improved evaluation metrics
- Streaming AI responses

---

## 🤝 Contributing

Contributions are welcome!

1. Fork the repository
2. Create a new feature branch
3. Commit your changes
4. Push to your branch
5. Open a Pull Request

---

## 👨‍💻 Author

**Nishan Shetty**

- GitHub: https://github.com/nishancshetty
- LinkedIn: https://www.linkedin.com/in/nishan-shetty-1526b8387/

---

## ⭐ Support

If you found this project useful, consider giving it a **Star** on GitHub. It helps support the project and encourages future development.
