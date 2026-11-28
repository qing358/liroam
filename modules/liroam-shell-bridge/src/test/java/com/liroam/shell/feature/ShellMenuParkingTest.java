package com.liroam.shell.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.ops.feature.MenuParking.Menu;
import com.liroam.schema.testing.ItSchema;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.security.enums.UserEnums;

/**
 * 菜单停放：隐藏的行连同子孙移出壳菜单表，分组因此没有可见子项时一并停放；打开后整行原值移回，菜单表 + 停放表行数守恒；
 * {@code R__liroam_menu} 重放写回已停放行时以停放为准；变化后清壳菜单与权限缓存。商家端同一机制（li_store_menu）。
 */
class ShellMenuParkingTest {

    private static DataSource ds;
    private static JdbcClient jdbc;
    @SuppressWarnings("rawtypes")
    private final Cache cache = mock(Cache.class);
    private ShellMenuParking parking;

    @BeforeAll
    static void migrate() {
        ds = ItSchema.migrated("shell_menu_parking");
        jdbc = JdbcClient.create(ds);
        for (String table : new String[] { "li_menu", "li_store_menu" }) {
            jdbc.sql("""
                    CREATE TABLE %s (
                      id bigint NOT NULL PRIMARY KEY, create_by varchar(255), create_time datetime(6), delete_flag bit(1), update_by varchar(255),
                      update_time datetime, description varchar(255), front_route varchar(255), icon varchar(255), level int, name varchar(255),
                      parent_id varchar(255), path varchar(255), sort_order %s, title varchar(255), permission varchar(255))
                      CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci""".formatted(table, table.equals("li_menu") ? "decimal(10,2)" : "varchar(255)"))
                    .update();
        }
    }

    @BeforeEach
    void reset_() {
        jdbc.sql("DELETE FROM li_menu").update();
        jdbc.sql("DELETE FROM li_store_menu").update();
        jdbc.sql("DELETE FROM lr_menu_parking").update();
        // 促销(1) › 促销管理(11) › 优惠券(111)、满减(112)；促销(1) › 直播管理(12) › 直播(121)；客户(2) › 客户管理(21) › 列表(211)、分组(212)
        jdbc.sql("""
                INSERT INTO li_menu (id, create_by, create_time, delete_flag, level, name, parent_id, sort_order, title, front_route, permission) VALUES
                  (1, 'admin', '2021-03-01 10:00:00.123456', b'0', 0, 'promotions', '0', 0.30, '促销', NULL, NULL),
                  (11, 'admin', NULL, b'0', 1, 'pm', '1', 0, '促销管理', 'Main', NULL),
                  (111, 'admin', NULL, b'0', 2, 'coupon', '11', 0, '优惠券', 'promotions/coupon', '/manager/promotion/coupon*'),
                  (112, 'admin', NULL, b'0', 2, 'fullDiscount', '11', 1, '满减', 'promotions/full', NULL),
                  (12, 'admin', NULL, b'0', 1, 'live', '1', 2, '直播管理', 'Main', NULL),
                  (121, 'admin', NULL, b'1', 2, 'liveList', '12', 0, '直播', 'promotions/live', NULL),
                  (2, 'admin', NULL, b'0', 0, 'member', '0', 0, '客户', NULL, NULL),
                  (21, 'admin', NULL, b'0', 1, 'mm', '2', 0, '客户管理', 'Main', NULL),
                  (211, 'admin', NULL, b'0', 2, 'memberList', '21', 0, '客户列表', 'member/list', NULL),
                  (212, 'admin', NULL, b'0', 2, 'memberGroup', '21', 1, '会员分组', 'member/group', NULL)""").update();
        jdbc.sql("""
                INSERT INTO li_store_menu (id, level, name, parent_id, sort_order, title) VALUES
                  (5, 0, 'finance', '0', '2', '财务'), (51, 1, 'bill', '5', '0', '财务管理'), (511, 2, 'bill', '51', '0', '店铺结算'),
                  (52, 1, 'invoice', '5', '1', '发票管理'), (521, 2, 'invoice', '52', '0', '发票管理')""").update();
        parking = new ShellMenuParking(jdbc, cache);
    }

    private static Set<Long> live(String table) {
        return Set.copyOf(jdbc.sql("SELECT id FROM " + table).query(Long.class).list());
    }

    private static Set<String> parked(String kind) {
        return Set.copyOf(jdbc.sql("SELECT menu_id FROM lr_menu_parking WHERE kind = ?").param(kind).query(String.class).list());
    }

    @Test
    @SuppressWarnings("unchecked")
    void parksHiddenRowsWithDescendantsAndEmptiedGroupsThenRestoresOriginalRows() {
        Map<String, Object> before = jdbc.sql("SELECT * FROM li_menu WHERE id = 1").query().singleRow();

        int count = parking.sync(Menu.MANAGER_MENU, Set.of("111", "112", "12", "212", "999"));

        assertThat(parked("MANAGER_MENU")).as("直播管理带子孙；促销管理与促销因此变空也停放；客户管理还有客户列表不停；不存在的 id 忽略")
                .containsExactlyInAnyOrder("111", "112", "11", "12", "121", "1", "212");
        assertThat(count).isEqualTo(7);
        assertThat(live("li_menu")).containsExactlyInAnyOrder(2L, 21L, 211L);
        verify(cache).vagueDel(CachePrefix.USER_MENU.getPrefix(UserEnums.MANAGER));
        verify(cache).vagueDel(CachePrefix.PERMISSION_LIST.getPrefix(UserEnums.MANAGER));

        reset(cache);
        assertThat(parking.sync(Menu.MANAGER_MENU, Set.of("111", "112", "12", "212"))).isEqualTo(7);
        verify(cache, never()).vagueDel(CachePrefix.USER_MENU.getPrefix(UserEnums.MANAGER));

        assertThat(parking.sync(Menu.MANAGER_MENU, Set.of("12"))).as("打开促销管理两项：促销与促销管理随之移回").isEqualTo(2);
        assertThat(live("li_menu")).containsExactlyInAnyOrder(1L, 11L, 111L, 112L, 2L, 21L, 211L, 212L);

        assertThat(parking.sync(Menu.MANAGER_MENU, Set.of())).isZero();
        assertThat(live("li_menu")).hasSize(10);
        assertThat(jdbc.sql("SELECT * FROM li_menu WHERE id = 1").query().singleRow()).as("整行原值移回").isEqualTo(before);
        assertThat(jdbc.sql("SELECT CONCAT(delete_flag + 0, '/', title, '/', parent_id) FROM li_menu WHERE id = 121").query(String.class).single())
                .isEqualTo("1/直播/12");
        assertThat(jdbc.sql("SELECT permission FROM li_menu WHERE id = 111").query(String.class).single()).isEqualTo("/manager/promotion/coupon*");
        assertThat(jdbc.sql("SELECT front_route IS NULL FROM li_menu WHERE id = 1").query(Boolean.class).single()).as("NULL 仍是 NULL").isTrue();
    }

    @Test
    void reinsertedParkedRowIsParkedAgainAndRowCountsStayConsistent() {
        parking.sync(Menu.MANAGER_MENU, Set.of("212"));
        jdbc.sql("INSERT INTO li_menu (id, level, name, parent_id, sort_order, title) VALUES (212, 2, 'memberGroup', '21', 1, '会员分组（重放）')").update();

        assertThat(parking.sync(Menu.MANAGER_MENU, Set.of("212"))).isEqualTo(1);

        assertThat(live("li_menu")).doesNotContain(212L).hasSize(9);
        assertThat(jdbc.sql("SELECT JSON_UNQUOTE(JSON_EXTRACT(row_json, '$.title')) FROM lr_menu_parking WHERE menu_id = '212'").query(String.class)
                .single()).as("以最新写回的行为准").isEqualTo("会员分组（重放）");
        parking.sync(Menu.MANAGER_MENU, Set.of());
        assertThat(live("li_menu")).hasSize(10);
        assertThat(parked("MANAGER_MENU")).isEmpty();
    }

    @Test
    void storeMenusUseStoreTableAndStoreCaches() {
        assertThat(parking.sync(Menu.STORE_MENU, Set.of("52", "511"))).isEqualTo(5);

        assertThat(live("li_store_menu")).isEmpty();
        assertThat(live("li_menu")).hasSize(10);
        verify(cache).vagueDel(CachePrefix.STORE_USER_MENU.getPrefix());
        verify(cache).vagueDel(CachePrefix.PERMISSION_LIST.getPrefix(UserEnums.STORE));

        parking.sync(Menu.STORE_MENU, Set.of("52"));
        assertThat(live("li_store_menu")).containsExactlyInAnyOrder(5L, 51L, 511L);
        assertThat(jdbc.sql("SELECT sort_order FROM li_store_menu WHERE id = 5").query(String.class).single()).isEqualTo("2");
    }
}
