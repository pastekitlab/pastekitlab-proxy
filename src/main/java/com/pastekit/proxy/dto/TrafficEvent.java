package com.pastekit.proxy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 流量事件数据传输对象
 * 用于标准化传输给 WebSocket 客户端的数据格式
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)  // 忽略未知字段，避免解析失败
public class TrafficEvent {
    
    /**
     * 事件唯一标识符
     */
    private String eventId;
    
    /**
     * 事件类型：REQUEST / RESPONSE
     */
    private EventType type;
    
    /**
     * 流量方向：INBOUND / OUTBOUND
     */
    private Direction direction;
    
    /**
     * 请求 URL
     */
    private String url;
    
    /**
     * HTTP 方法
     */
    private String method;
    
    /**
     * HTTP 状态码（仅响应）
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Integer statusCode;
    
    /**
     * 请求的唯一标识
     */
    private String requestId;
    
    /**
     * HTTP 头
     */
    private Map<String, String> requestHeaders;
    private Map<String, String> responseHeaders;
    
    /**
     * HTTP 体（可能经过 Base64 编码或截断）
     */
    private String requestBody;
    private String responseBody;
    
    /**
     * 时间戳（毫秒）
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long timestamp;
    
    /**
     * 延迟时间（毫秒，仅响应）
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long latency;
    
    /**
     * 内容类型
     */
    private String contentType;
    
    /**
     * 是否被截断
     */
    private Boolean truncated;
    
    /**
     * 原始内容长度
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long originalContentLength;
    
    public enum EventType {
        REQUEST, RESPONSE,MOCK,UNMOCK
    }
    
    public enum Direction {
        INBOUND, OUTBOUND
    }
    
    /**
     * 默认构造函数（供 Jackson 反序列化使用）
     */
    public TrafficEvent() {
        this.eventId = UUID.randomUUID().toString();
        this.timestamp = System.currentTimeMillis();
        this.requestHeaders = new HashMap<>();
        this.responseHeaders = new HashMap<>();
    }
    
    public static Builder builder() {
        return new Builder();
    }
    
    public static class Builder {
        private final TrafficEvent event = new TrafficEvent();
        
        public Builder type(EventType type) {
            event.type = type;
            return this;
        }
        
        public Builder direction(Direction direction) {
            event.direction = direction;
            return this;
        }
        
        public Builder url(String url) {
            event.url = url;
            return this;
        }
        
        public Builder method(String method) {
            event.method = method;
            return this;
        }
        
        public Builder statusCode(Integer statusCode) {
            event.statusCode = statusCode;
            return this;
        }
        
        public Builder requestId(String requestId) {
            event.requestId = requestId;
            return this;
        }
        
        public Builder requestHeader(String name, String value) {
            event.requestHeaders.put(name, value);
            return this;
        }
        
        public Builder requestHeaders(Map<String, String> headers) {
            event.requestHeaders.putAll(headers);
            return this;
        }
        
        public Builder responseHeader(String name, String value) {
            event.responseHeaders.put(name, value);
            return this;
        }
        
        public Builder responseHeaders(Map<String, String> headers) {
            event.responseHeaders.putAll(headers);
            return this;
        }
        
        public Builder body(String body) {
            // 根据类型设置到不同的字段
            if (event.type == EventType.REQUEST) {
                event.requestBody = body;
            } else {
                event.responseBody = body;
            }
            return this;
        }
        
        public Builder requestBody(String requestBody) {
            event.requestBody = requestBody;
            return this;
        }
        
        public Builder responseBody(String responseBody) {
            event.responseBody = responseBody;
            return this;
        }
        
        public Builder timestamp(Long timestamp) {
            event.timestamp = timestamp;
            return this;
        }
        
        public Builder latency(Long latency) {
            event.latency = latency;
            return this;
        }
        
        public Builder contentType(String contentType) {
            event.contentType = contentType;
            return this;
        }
        
        public Builder truncated(Boolean truncated) {
            event.truncated = truncated;
            return this;
        }
        
        public Builder originalContentLength(Long originalContentLength) {
            event.originalContentLength = originalContentLength;
            return this;
        }
        
        public TrafficEvent build() {
            return event;
        }
    }
    
    // Getters and Setters
    public String getEventId() {
        return eventId;
    }
    
    public void setEventId(String eventId) {
        this.eventId = eventId;
    }
    
    public EventType getType() {
        return type;
    }
    
    public void setType(EventType type) {
        this.type = type;
    }
    
    public Direction getDirection() {
        return direction;
    }
    
    public void setDirection(Direction direction) {
        this.direction = direction;
    }
    
    public String getUrl() {
        return url;
    }
    
    public void setUrl(String url) {
        this.url = url;
    }
    
    public String getMethod() {
        return method;
    }
    
    public void setMethod(String method) {
        this.method = method;
    }
    
    public Integer getStatusCode() {
        return statusCode;
    }
    
    public void setStatusCode(Integer statusCode) {
        this.statusCode = statusCode;
    }
    
    public String getRequestId() {
        return requestId;
    }
    
    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }
    
    public Map<String, String> getRequestHeaders() {
        return requestHeaders;
    }
    
    public void setRequestHeaders(Map<String, String> requestHeaders) {
        this.requestHeaders = requestHeaders;
    }
    
    public Map<String, String> getResponseHeaders() {
        return responseHeaders;
    }
    
    public void setResponseHeaders(Map<String, String> responseHeaders) {
        this.responseHeaders = responseHeaders;
    }
    
    public String getRequestBody() {
        return requestBody;
    }
    
    public void setRequestBody(String requestBody) {
        this.requestBody = requestBody;
    }
    
    public String getResponseBody() {
        return responseBody;
    }
    
    public void setResponseBody(String responseBody) {
        this.responseBody = responseBody;
    }
    
    public Long getTimestamp() {
        return timestamp;
    }
    
    public void setTimestamp(Long timestamp) {
        this.timestamp = timestamp;
    }
    
    public Long getLatency() {
        return latency;
    }
    
    public void setLatency(Long latency) {
        this.latency = latency;
    }
    
    public String getContentType() {
        return contentType;
    }
    
    public void setContentType(String contentType) {
        this.contentType = contentType;
    }
    
    public Boolean getTruncated() {
        return truncated;
    }
    
    public void setTruncated(Boolean truncated) {
        this.truncated = truncated;
    }
    
    public Long getOriginalContentLength() {
        return originalContentLength;
    }
    
    public void setOriginalContentLength(Long originalContentLength) {
        this.originalContentLength = originalContentLength;
    }
    
    @Override
    public String toString() {
        return "TrafficEvent{" +
                "eventId='" + eventId + '\'' +
                ", type=" + type +
                ", direction=" + direction +
                ", url='" + url + '\'' +
                ", method='" + method + '\'' +
                ", statusCode=" + statusCode +
                '}';
    }
}
