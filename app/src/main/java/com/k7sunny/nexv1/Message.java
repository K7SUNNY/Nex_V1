package com.k7sunny.nexv1;

public class Message {
    public static final int TYPE_USER = 0;
    public static final int TYPE_AI = 1;
    public static final int TYPE_TYPING = 2;

    private String text;
    private StringBuilder streamingBuffer = null;
    private int type;
    private boolean isActionsVisible = false;
    private String memoryTag = null;
    private String imageUri = null;
    private String documentName = null;
    private String modelName = null;

    private boolean isThinkingExpanded = false;

    public Message(String text, int type) {
        this.text = text;
        this.type = type;
    }

    public Message(String text, int type, String imageUri) {
        this.text = text;
        this.type = type;
        if (imageUri != null && imageUri.startsWith("doc:")) {
            this.documentName = imageUri.substring(4);
            this.imageUri = null;
        } else {
            this.imageUri = imageUri;
        }
    }

    public Message(String text, int type, String imageUri, String documentName) {
        this.text = text;
        this.type = type;
        this.imageUri = imageUri;
        this.documentName = documentName;
    }

    public Message(Message other) {
        this.text = other.getText();
        this.type = other.type;
        this.isActionsVisible = other.isActionsVisible;
        this.isThinkingExpanded = other.isThinkingExpanded;
        this.memoryTag = other.memoryTag;
        this.imageUri = other.imageUri;
        this.documentName = other.documentName;
        this.modelName = other.modelName;
    }

    public boolean isThinkingExpanded() {
        return isThinkingExpanded;
    }

    public void setThinkingExpanded(boolean thinkingExpanded) {
        this.isThinkingExpanded = thinkingExpanded;
    }

    public String getText() {
        if (streamingBuffer != null) {
            text = streamingBuffer.toString();
            streamingBuffer = null;
        }
        return text;
    }

    public void setText(String text) {
        this.streamingBuffer = null;
        this.text = text;
    }

    public void appendText(String token) {
        if (token == null || token.isEmpty()) return;
        if (streamingBuffer == null) {
            streamingBuffer = new StringBuilder(text != null ? text : "");
        }
        streamingBuffer.append(token);
    }

    public int getType() {
        return type;
    }

    public void setType(int type) {
        this.type = type;
    }

    public boolean isActionsVisible() {
        return isActionsVisible;
    }

    public void setActionsVisible(boolean visible) {
        this.isActionsVisible = visible;
    }

    public String getMemoryTag() {
        return memoryTag;
    }

    public void setMemoryTag(String memoryTag) {
        this.memoryTag = memoryTag;
    }

    public String getImageUri() {
        return imageUri;
    }

    public void setImageUri(String imageUri) {
        this.imageUri = imageUri;
    }

    public String getDocumentName() {
        return documentName;
    }

    public void setDocumentName(String documentName) {
        this.documentName = documentName;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }
}