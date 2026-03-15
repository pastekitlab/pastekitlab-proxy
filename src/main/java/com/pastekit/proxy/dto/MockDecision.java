package com.pastekit.proxy.dto;

public class MockDecision {
    private boolean shouldMock;
    private String mockBody;

    public MockDecision(boolean shouldMock, String mockBody) {
        this.shouldMock = shouldMock;
        this.mockBody = mockBody;
    }

    public boolean isShouldMock() {
        return shouldMock;
    }

    public void setShouldMock(boolean shouldMock) {
        this.shouldMock = shouldMock;
    }

    public String getMockBody() {
        return mockBody;
    }

    public void setMockBody(String mockBody) {
        this.mockBody = mockBody;
    }
    
    /**
     * 判断是否应该进行 Mock（提供便捷的布尔判断方法）
     */
    public boolean shouldMock() {
        return shouldMock && mockBody != null && !mockBody.isEmpty();
    }
}
