package com.codebaseqa.model;

/** A chunk that has been embedded (vector attached). */
public class EmbeddedChunk {
    private String id;
    private String content;
    private float[] embedding;
    private String file;
    private int startLine;
    private int endLine;
    private String language;

    public EmbeddedChunk() {}

    public EmbeddedChunk(String id, String content, float[] embedding,
                         String file, int startLine, int endLine, String language) {
        this.id = id;
        this.content = content;
        this.embedding = embedding;
        this.file = file;
        this.startLine = startLine;
        this.endLine = endLine;
        this.language = language;
    }

    public static Builder builder() { return new Builder(); }

    public String  getId()        { return id; }
    public String  getContent()   { return content; }
    public float[] getEmbedding() { return embedding; }
    public String  getFile()      { return file; }
    public int     getStartLine() { return startLine; }
    public int     getEndLine()   { return endLine; }
    public String  getLanguage()  { return language; }

    public void setId(String id)               { this.id = id; }
    public void setContent(String content)     { this.content = content; }
    public void setEmbedding(float[] embedding){ this.embedding = embedding; }
    public void setFile(String file)           { this.file = file; }
    public void setStartLine(int startLine)    { this.startLine = startLine; }
    public void setEndLine(int endLine)        { this.endLine = endLine; }
    public void setLanguage(String language)   { this.language = language; }

    public static class Builder {
        private String id;
        private String content;
        private float[] embedding;
        private String file;
        private int startLine;
        private int endLine;
        private String language;

        public Builder id(String id)               { this.id = id; return this; }
        public Builder content(String content)     { this.content = content; return this; }
        public Builder embedding(float[] embedding){ this.embedding = embedding; return this; }
        public Builder file(String file)           { this.file = file; return this; }
        public Builder startLine(int startLine)    { this.startLine = startLine; return this; }
        public Builder endLine(int endLine)        { this.endLine = endLine; return this; }
        public Builder language(String language)   { this.language = language; return this; }

        public EmbeddedChunk build() {
            return new EmbeddedChunk(id, content, embedding, file, startLine, endLine, language);
        }
    }
}
