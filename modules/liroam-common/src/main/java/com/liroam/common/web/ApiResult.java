package com.liroam.common.web;

/**
 * 自有接口的返回包，字段与壳 {@code ResultMessage} 一致（success/message/code/timestamp/result），三端前端拦截器无需区分。
 */
public record ApiResult<T>(boolean success, String message, int code, long timestamp, T result) {

    public static final int OK = 200;
    public static final int USER_ERROR = 400;
    /** 功能开关已关闭的入口（计划 K1）；取值避开壳 {@code ResultCode} 已用码。前端据此提示，不按普通业务错误重试。 */
    public static final int FEATURE_DISABLED = 91001;
    public static final String FEATURE_DISABLED_MESSAGE = "该功能暂未开放";

    public static <T> ApiResult<T> ok(T result) {
        return new ApiResult<>(true, "成功", OK, System.currentTimeMillis(), result);
    }

    public static <T> ApiResult<T> fail(String message) {
        return new ApiResult<>(false, message, USER_ERROR, System.currentTimeMillis(), null);
    }

    public static <T> ApiResult<T> featureDisabled() {
        return new ApiResult<>(false, FEATURE_DISABLED_MESSAGE, FEATURE_DISABLED, System.currentTimeMillis(), null);
    }
}
