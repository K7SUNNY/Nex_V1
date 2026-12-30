package com.k7sunny.nexv1.data;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(entities = {ChatSessionEntity.class, ChatMessageEntity.class, MemoryEntity.class}, version = 5, exportSchema = false)
public abstract class NexDatabase extends RoomDatabase {
    private static volatile NexDatabase INSTANCE;

    public abstract ChatHistoryDao chatHistoryDao();
    public abstract MemoryDao memoryDao();

    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            // 1. Clean up duplicate memories before adding unique index
            database.execSQL("DELETE FROM memories WHERE id NOT IN (SELECT MIN(id) FROM memories GROUP BY content)");
            
            // 2. Add indices to memories table
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_memories_content` ON `memories` (`content`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_memories_is_pinned` ON `memories` (`is_pinned`)");
        }
    };

    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE chat_messages ADD COLUMN image_uri TEXT");
        }
    };

    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE chat_messages ADD COLUMN document_name TEXT");
            database.execSQL("ALTER TABLE chat_messages ADD COLUMN model_name TEXT");
            // Backfill legacy overloaded image_uri prefixes into their dedicated columns
            database.execSQL("UPDATE chat_messages SET document_name = SUBSTR(image_uri, 5), image_uri = NULL WHERE type = 0 AND image_uri LIKE 'doc:%'");
            database.execSQL("UPDATE chat_messages SET model_name = SUBSTR(image_uri, 7), image_uri = NULL WHERE type = 1 AND image_uri LIKE 'model:%'");
        }
    };

    public static NexDatabase getDatabase(final Context context) {
        if (INSTANCE == null) {
            synchronized (NexDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(context.getApplicationContext(),
                                    NexDatabase.class, "nex_database")
                            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
