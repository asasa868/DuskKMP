/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 仪器测试用数据库，验证旧行在加列迁移后仍可读取。
 */
package io.github.asasa868.dusk.samples.android;

import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.RoomDatabase;

@Entity(tableName = "records")
class RecordRow {
    @PrimaryKey public int id;
    public String tag;
}

/** 仅由测试宿主创建的第二版数据库。 */
@Database(entities = {RecordRow.class}, version = 2, exportSchema = false)
public abstract class SessionDatabase extends RoomDatabase {}
