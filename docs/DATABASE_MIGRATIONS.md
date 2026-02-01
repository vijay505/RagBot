# Flyway Database Migration Guide

## Overview
This project uses Flyway for database schema versioning and migrations.
Migrations are located in `src/main/resources/db/migration/`.

## Naming Convention
```
V{version}__{description}.sql
```
- **V** - Required prefix for versioned migrations
- **version** - Numeric version (1, 2, 3... or 1.1, 1.2, 2.0...)
- **__** - Double underscore separator (required)
- **description** - Snake_case description of the change

Examples:
- `V7__add_user_email_column.sql`
- `V8__create_audit_log_table.sql`
- `V9__add_index_on_documents.sql`

## Migration Types

### 1. Adding a Column
```sql
-- V7__add_user_email.sql
ALTER TABLE user_profile ADD COLUMN email VARCHAR(255);
ALTER TABLE user_profile ADD COLUMN email_verified BOOLEAN DEFAULT FALSE;
```

### 2. Creating a New Table
```sql
-- V8__create_audit_log.sql
CREATE TABLE IF NOT EXISTS audit_log (
    id BIGSERIAL PRIMARY KEY,
    action VARCHAR(50) NOT NULL,
    entity_type VARCHAR(100) NOT NULL,
    entity_id BIGINT,
    user_id BIGINT REFERENCES user_profile(id),
    details JSONB,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS audit_log_entity_idx ON audit_log(entity_type, entity_id);
CREATE INDEX IF NOT EXISTS audit_log_user_idx ON audit_log(user_id);
```

### 3. Adding an Index
```sql
-- V9__add_performance_indexes.sql
CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_documents_upload_date 
    ON documents(upload_date DESC);
```

### 4. Modifying a Column (with data migration)
```sql
-- V10__expand_role_column.sql
-- Step 1: Add new column
ALTER TABLE user_profile ADD COLUMN role_new VARCHAR(100);

-- Step 2: Migrate data
UPDATE user_profile SET role_new = role;

-- Step 3: Drop old, rename new
ALTER TABLE user_profile DROP COLUMN role;
ALTER TABLE user_profile RENAME COLUMN role_new TO role;
ALTER TABLE user_profile ALTER COLUMN role SET NOT NULL;
ALTER TABLE user_profile ALTER COLUMN role SET DEFAULT 'Backend Engineer';
```

### 5. Adding a Foreign Key Constraint
```sql
-- V11__add_document_owner.sql
ALTER TABLE documents ADD COLUMN owner_id BIGINT;
ALTER TABLE documents ADD CONSTRAINT fk_documents_owner 
    FOREIGN KEY (owner_id) REFERENCES user_profile(id) ON DELETE SET NULL;
```

### 6. Removing a Column (careful!)
```sql
-- V12__remove_deprecated_column.sql
-- Always backup data first in production!
ALTER TABLE user_profile DROP COLUMN IF EXISTS deprecated_field;
```

### 7. Seed/Reference Data
```sql
-- V13__add_default_roles.sql
INSERT INTO roles (name, description) VALUES 
    ('ADMIN', 'Administrator with full access'),
    ('USER', 'Standard user'),
    ('VIEWER', 'Read-only access')
ON CONFLICT (name) DO NOTHING;
```

## Best Practices

### DO ✅
- Use `IF NOT EXISTS` / `IF EXISTS` for idempotency
- Test migrations on a copy of production data
- Keep migrations small and focused
- Use `CONCURRENTLY` for index creation on large tables
- Include rollback comments (even if manual)
- Backup before running migrations in production

### DON'T ❌
- Never modify an already-applied migration
- Never delete migration files that have been applied
- Don't use DDL transactions for operations that can't be rolled back
- Avoid data-heavy migrations during peak hours

## Rollback Strategy

Flyway Community doesn't support automatic rollback. Options:

### Option 1: Forward-Fix Migration
```sql
-- V14__fix_previous_migration.sql
-- Undo what V13 did incorrectly
ALTER TABLE user_profile DROP COLUMN IF EXISTS wrong_column;
ALTER TABLE user_profile ADD COLUMN correct_column VARCHAR(100);
```

### Option 2: Manual Rollback Script (keep alongside migrations)
```
db/rollback/
├── R7__rollback_add_user_email.sql
├── R8__rollback_create_audit_log.sql
```

### Option 3: Flyway Teams (paid) - Supports undo migrations

## Running Migrations

### Automatic (default)
Migrations run automatically on application startup.

### Manual via Maven
```bash
# Run pending migrations
mvn flyway:migrate

# Check migration status
mvn flyway:info

# Validate migrations
mvn flyway:validate

# Repair checksum mismatches (use carefully!)
mvn flyway:repair
```

### Environment-Specific Migrations
Use Spring profiles in application.yml:
```yaml
spring:
  flyway:
    locations: classpath:db/migration,classpath:db/migration/{vendor}
```

## Troubleshooting

### Checksum Mismatch
If you accidentally modified an applied migration:
```bash
mvn flyway:repair
```

### Migration Failed Halfway
1. Fix the issue manually in the database
2. Run `flyway:repair` to mark as successful
3. Or delete the failed entry from `flyway_schema_history`

### Check Applied Migrations
```sql
SELECT version, description, installed_on, success 
FROM flyway_schema_history 
ORDER BY installed_rank;
```

## Configuration Reference
See `application.yml`:
```yaml
spring:
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true
    baseline-version: 0
    validate-on-migrate: true
```
