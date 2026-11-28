package com.liroam.shell.feature;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.ops.feature.MenuParking;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.security.enums.UserEnums;

/**
 * 功能开关的菜单停放（集成方案 §4.1）：壳 {@code BaseEntity.deleteFlag} 没有 {@code @TableLogic}，超管菜单树取全表，改 {@code delete_flag} 隐藏不了，
 * 所以把行整行移到 {@code lr_menu_parking}（列按 information_schema 现读，上游加列也能原样移回），打开时移回。非超管角色的授权行不动。
 * 移动后清壳菜单与权限缓存（壳缓存用户菜单 300 秒）。
 */
public class ShellMenuParking implements MenuParking {

    private final JdbcClient jdbc;
    private final Cache<?> cache;

    public ShellMenuParking(JdbcClient jdbc, Cache<?> cache) {
        this.jdbc = jdbc;
        this.cache = cache;
    }

    private record Column(String name, boolean bit) {
    }

    @Override
    public int sync(Menu menu, Set<String> hiddenIds) {
        String table = menu == Menu.MANAGER_MENU ? "li_menu" : "li_store_menu";
        List<Column> columns = columns(table);
        if (columns.isEmpty()) {
            return parkedCount(menu);
        }

        Map<String, String> parentOf = new HashMap<>();
        jdbc.sql("SELECT CAST(id AS CHAR) id, parent_id FROM " + table).query((rs, i) -> parentOf.put(rs.getString(1), rs.getString(2))).list();
        Set<String> live = Set.copyOf(parentOf.keySet());
        Map<String, String> parkedParents = new HashMap<>();
        jdbc.sql("SELECT menu_id, JSON_UNQUOTE(JSON_EXTRACT(row_json, '$.parent_id')) FROM lr_menu_parking WHERE kind = ?").param(menu.name())
                .query((rs, i) -> parkedParents.put(rs.getString(1), rs.getString(2))).list();
        parkedParents.forEach(parentOf::putIfAbsent);

        Set<String> target = target(parentOf, hiddenIds);
        List<String> toPark = live.stream().filter(target::contains).toList();
        List<String> toRestore = parkedParents.keySet().stream().filter(id -> !target.contains(id)).toList();
        List<String> restoreRows = toRestore.stream().filter(id -> !live.contains(id)).toList();
        boolean changed = !toPark.isEmpty() || !restoreRows.isEmpty();

        if (!toPark.isEmpty()) {
            jdbc.sql("DELETE FROM lr_menu_parking WHERE kind = :kind AND menu_id IN (:ids)").param("kind", menu.name()).param("ids", toPark).update();
            jdbc.sql("INSERT INTO lr_menu_parking (kind, menu_id, row_json) SELECT :kind, CAST(id AS CHAR), " + rowJson(columns) + " FROM " + table
                    + " WHERE CAST(id AS CHAR) IN (:ids)").param("kind", menu.name()).param("ids", toPark).update();
            jdbc.sql("DELETE FROM " + table + " WHERE CAST(id AS CHAR) IN (:ids)").param("ids", toPark).update();
        }
        if (!restoreRows.isEmpty()) {
            jdbc.sql("INSERT INTO " + table + " (" + columns.stream().map(c -> "`" + c.name() + "`").collect(Collectors.joining(", ")) + ") SELECT "
                    + columns.stream().map(ShellMenuParking::fromJson).collect(Collectors.joining(", "))
                    + " FROM lr_menu_parking WHERE kind = :kind AND menu_id IN (:ids)").param("kind", menu.name()).param("ids", restoreRows).update();
        }
        if (!toRestore.isEmpty()) {
            jdbc.sql("DELETE FROM lr_menu_parking WHERE kind = :kind AND menu_id IN (:ids)").param("kind", menu.name()).param("ids", toRestore)
                    .update();
        }
        if (changed) {
            evictCaches(menu);
        }
        return parkedCount(menu);
    }

    /** 隐藏行 + 全部子孙；再自下而上补上所有子项都已停放的上级分组。 */
    static Set<String> target(Map<String, String> parentOf, Set<String> hiddenIds) {
        Map<String, List<String>> children = new HashMap<>();
        parentOf.forEach((id, parent) -> children.computeIfAbsent(String.valueOf(parent), k -> new ArrayList<>()).add(id));
        Set<String> target = new HashSet<>();
        List<String> queue = new ArrayList<>(hiddenIds.stream().filter(parentOf::containsKey).toList());
        while (!queue.isEmpty()) {
            String id = queue.remove(queue.size() - 1);
            if (target.add(id)) {
                queue.addAll(children.getOrDefault(id, List.of()));
            }
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Map.Entry<String, List<String>> e : children.entrySet()) {
                String group = e.getKey();
                if (parentOf.containsKey(group) && !target.contains(group) && target.containsAll(e.getValue())) {
                    target.add(group);
                    grew = true;
                }
            }
        }
        return target;
    }

    private List<Column> columns(String table) {
        return jdbc.sql("""
                SELECT column_name, data_type FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = ? ORDER BY ordinal_position
                """).param(table).query((rs, i) -> new Column(rs.getString(1), "bit".equalsIgnoreCase(rs.getString(2)))).list();
    }

    private static String rowJson(List<Column> columns) {
        return "JSON_OBJECT(" + columns.stream().map(c -> "'" + c.name() + "', " + (c.bit() ? "`" + c.name() + "` + 0" : "`" + c.name() + "`"))
                .collect(Collectors.joining(", ")) + ")";
    }

    private static String fromJson(Column c) {
        String value = "JSON_EXTRACT(row_json, '$.\"" + c.name() + "\"')";
        return "IF(JSON_TYPE(" + value + ") = 'NULL', NULL, " + (c.bit() ? "CAST(" + value + " AS UNSIGNED)" : "JSON_UNQUOTE(" + value + ")") + ")";
    }

    private int parkedCount(Menu menu) {
        return jdbc.sql("SELECT COUNT(*) FROM lr_menu_parking WHERE kind = ?").param(menu.name()).query(Integer.class).single();
    }

    private void evictCaches(Menu menu) {
        if (menu == Menu.MANAGER_MENU) {
            cache.vagueDel(CachePrefix.USER_MENU.getPrefix(UserEnums.MANAGER));
            cache.vagueDel(CachePrefix.PERMISSION_LIST.getPrefix(UserEnums.MANAGER));
        } else {
            cache.vagueDel(CachePrefix.STORE_USER_MENU.getPrefix());
            cache.vagueDel(CachePrefix.PERMISSION_LIST.getPrefix(UserEnums.STORE));
        }
    }
}
