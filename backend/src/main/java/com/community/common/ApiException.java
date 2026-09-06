package com.community.common;

public class ApiException extends RuntimeException {
    public final int status;
    public ApiException(int status, String message) { super(message); this.status = status; }
    public static ApiException bad(String message) { return new ApiException(400, message); }
    public static ApiException forbidden() { return new ApiException(403, "无权执行此操作"); }
    public static ApiException missing() { return new ApiException(404, "记录不存在"); }
    public static ApiException conflict(String message) { return new ApiException(409, message); }
}
