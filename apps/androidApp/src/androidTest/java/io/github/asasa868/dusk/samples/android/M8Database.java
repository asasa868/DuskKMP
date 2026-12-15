/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 16:05"
 * @version 0.1.0-alpha01
 * @description 仪器测试用真实 Room 数据库，含敏感列与二进制列供调试脱敏验证。
 */
package io.github.asasa868.dusk.samples.android;

import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.RoomDatabase;

@Entity(tableName = "m8_users")
class M8UserRow {
    @PrimaryKey public int id;
    public String email;
    public byte[] avatar;
    public String note;
}

/** 仅由阶段八设备测试创建的 Room 数据库。 */
@Database(entities = {M8UserRow.class}, version = 1, exportSchema = false)
public abstract class M8Database extends RoomDatabase {}
