package com.liroam.shell.security;

import java.util.function.Supplier;

import cn.lili.common.security.AuthUser;
import cn.lili.common.security.enums.UserEnums;

/**
 * K5：以自营店身份调壳的店铺写服务（如 {@code GoodsService.addGoods}）。壳只认 {@code role=STORE} 与 {@code storeId}，
 * 店铺名与是否自营由壳按 storeId 读店铺记录；调用方负责先确认该店是营业中的自营店。
 */
public final class SelfStoreOperator {

    private SelfStoreOperator() {
    }

    public static <T> T call(String storeId, String storeName, Supplier<T> action) {
        AuthUser user = new AuthUser(SystemOperator.USERNAME, "0", SystemOperator.NICK_NAME, null, UserEnums.STORE);
        user.setStoreId(storeId);
        user.setStoreName(storeName);
        return SystemOperator.callAs(user, action);
    }
}
