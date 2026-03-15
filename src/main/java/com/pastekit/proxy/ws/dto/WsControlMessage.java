package com.pastekit.proxy.ws.dto;

import com.alibaba.fastjson2.annotation.JSONField;

import java.util.List;

/**
 * WebSocket 控制消息
 * 用于客户端下发的指令消息
 */
public class WsControlMessage {
    
    /**
     * 消息类型
     */
    @JSONField(name = "type")
    private String type;
    
    /**
     * 消息数据
     */
    @JSONField(name = "data")
    private MessageData data;
    
    /**
     * 时间戳
     */
    @JSONField(name = "timestamp")
    private Long timestamp;
    
    // Getters and Setters
    public String getType() {
        return type;
    }
    
    public void setType(String type) {
        this.type = type;
    }
    
    public MessageData getData() {
        return data;
    }
    
    public void setData(MessageData data) {
        this.data = data;
    }
    
    public Long getTimestamp() {
        return timestamp;
    }
    
    public void setTimestamp(Long timestamp) {
        this.timestamp = timestamp;
    }
    
    /**
     * 消息数据结构
     */
    public static class MessageData {
        
        /**
         * 消息子类型
         */
        @JSONField(name = "msgType")
        private String msgType;
        
        /**
         * 域名列表（当 msgType 为 domain 时）
         */
        @JSONField(name = "domain")
        private java.util.List<String> domain;
        @JSONField(name = "mockUrls")
        private java.util.List<String> mockUrls;
        
        // Getters and Setters
        public String getMsgType() {
            return msgType;
        }
        
        public void setMsgType(String msgType) {
            this.msgType = msgType;
        }
        
        public java.util.List<String> getDomain() {
            return domain;
        }
        
        public void setDomain(java.util.List<String> domain) {
            this.domain = domain;
        }

        public List<String> getMockUrls() {
            return mockUrls;
        }

        public void setMockUrls(List<String> mockUrls) {
            this.mockUrls = mockUrls;
        }
    }
}
