package com.codebaseqa.model;

/** A single chunk of source code extracted from a file. */
public class Chunk {
    private String file;
    private int startLine;
    private int endLine;
    private String content;
    private String language;

    public Chunk() {}

    public Chunk(String file, int startLine, int endLine, String content, String language) {
        this.file = file;
        this.startLine = startLine;
        this.endLine = endLine;
        this.content = content;
        this.language = language;
    }

    public static Builder builder() { return new Builder(); }

    public String getFile()      { return file; }
    public int    getStartLine() { return startLine; }
    public int    getEndLine()   { return endLine; }
    public String getContent()   { return content; }
    public String getLanguage()  { return language; }

    public void setFile(String file)           { this.file = file; }
    public void setStartLine(int startLine)    { this.startLine = startLine; }
    public void setEndLine(int endLine)        { this.endLine = endLine; }
    public void setContent(String content)     { this.content = content; }
    public void setLanguage(String language)   { this.language = language; }

    public static class Builder {
        private String file;
        private int startLine;
        private int endLine;
        private String content;
        private String language;

        public Builder file(String file)           { this.file = file; return this; }
        public Builder startLine(int startLine)    { this.startLine = startLine; return this; }
        public Builder endLine(int endLine)        { this.endLine = endLine; return this; }
        public Builder content(String content)     { this.content = content; return this; }
        public Builder language(String language)   { this.language = language; return this; }

        public Chunk build() {
            return new Chunk(file, startLine, endLine, content, language);
        }
    }
}
