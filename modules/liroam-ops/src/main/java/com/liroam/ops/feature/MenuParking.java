package com.liroam.ops.feature;

import java.util.Set;

/**
 * 壳菜单停放端口（实现在 liroam-shell-bridge）：给定应隐藏的菜单 id，把它们连同子孙、以及因此没有可见子项的上级分组移出壳菜单表，
 * 其余停放行原样移回，并清壳菜单与权限缓存。幂等，可随时重跑。
 */
public interface MenuParking {

    enum Menu {
        /** 管理端 {@code li_menu}。 */
        MANAGER_MENU,
        /** 商家端 {@code li_store_menu}。 */
        STORE_MENU
    }

    /** 返回同步后该菜单表的停放行数。 */
    int sync(Menu menu, Set<String> hiddenIds);
}
