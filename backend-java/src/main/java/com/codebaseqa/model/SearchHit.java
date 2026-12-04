package com.codebaseqa.model;

/** One hit returned from ChromaDB similarity search. */
public class SearchHit {
    private String content;
    private String file;
    private int startLine;
    private int endLine;
    private double score;

    public SearchHit() {}

    public SearchHit(String content, String file, int startLine, int endLine, double score) {
        this.content = content;
        this.file = file;
        this.startLine = startLine;
        this.endLine = endLine;
        this.score = score;
    }

    public static Builder builder() { return new Builder(); }

    public String getContent()   { return content; }
    public String getFile()      { return file; }
    public int    getStartLine() { return startLine; }
    public int    getEndLine()   { return endLine; }
    public double getScore()     { return score; }

    public void setContent(String content)   { this.content = content; }
    public void setFile(String file)         { this.file = file; }
    public void setStartLine(int startLine)  { this.startLine = startLine; }
    public void setEndLine(int endLine)      { this.endLine = endLine; }
    public void setScore(double score)       { this.score = score; }

    public static class Builder {
        private String content;
        private String file;
        private int startLine;
        private int endLine;
        private double score;

        public Builder content(String content)   { this.content = content; return this; }
        public Builder file(String file)         { this.file = file; return this; }
        public Builder startLine(int startLine)  { this.startLine = startLine; return this; }
        public Builder endLine(int endLine)      { this.endLine = endLine; return this; }
        public Builder score(double score)       { this.score = score; return this; }

        public SearchHit build() {
            return new SearchHit(content, file, startLine, endLine, score);
        }
    }
}
