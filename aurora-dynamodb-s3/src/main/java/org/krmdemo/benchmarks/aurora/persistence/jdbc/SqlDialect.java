package org.krmdemo.benchmarks.aurora.persistence.jdbc;

import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Where the SQL databases differ in how they keep a {@link VersionedEntity}: the types of the id and of the
 * time, how JSON goes in and comes out, and how a field inside the payload is searched by. The statements
 * themselves are the same everywhere, in {@link EntityTable}.
 */
public sealed interface SqlDialect {

    /** An id as the value of a parameter. */
    Object id(UUID id);

    UUID id(ResultSet row, String column) throws SQLException;

    /** A time as the value of a parameter. */
    Object time(Instant time);

    Instant time(ResultSet row, String column) throws SQLException;

    /** The parameter {@code :payload} of an INSERT or UPDATE, a JSON text. */
    String payloadParameter();

    /** The column {@code payload} in a SELECT, read as a JSON text. */
    default String payloadColumn() {
        return "payload";
    }

    /**
     * A field of the payload in a condition.
     *
     * @param column its column, where the table needs one to have an index on it
     * @param path   its path inside the payload
     */
    default String field(String column, String... path) {
        return column;
    }

    /** Whether the store has to write the columns of {@link #field} itself; else the database derives them. */
    default boolean copiesFields() {
        return false;
    }

    /** {@code UUID}, {@code TIMESTAMPTZ}, {@code JSONB}; an index can be on an expression inside the JSON. */
    record Postgres() implements SqlDialect {

        @Override
        public Object id(UUID id) {
            return id;
        }

        @Override
        public UUID id(ResultSet row, String column) throws SQLException {
            return row.getObject(column, UUID.class);
        }

        @Override
        public Object time(Instant time) {
            return time.atOffset(ZoneOffset.UTC);
        }

        @Override
        public Instant time(ResultSet row, String column) throws SQLException {
            return row.getObject(column, OffsetDateTime.class).toInstant();
        }

        @Override
        public String payloadParameter() {
            return "CAST(:payload AS jsonb)";
        }

        @Override
        public String field(String column, String... path) {
            StringBuilder sql = new StringBuilder("payload");
            for (int i = 0; i < path.length; i++) {
                sql.append(i == path.length - 1 ? " ->> '" : " -> '").append(path[i]).append("'");
            }
            return sql.toString();
        }
    }

    /**
     * {@code BINARY(16)} (the bytes of a UUIDv7 sort by time), {@code DATETIME(3)} in UTC, {@code JSON}; the
     * searched fields are virtual generated columns with indexes.
     */
    record MySql() implements SqlDialect {

        @Override
        public Object id(UUID id) {
            return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
        }

        @Override
        public UUID id(ResultSet row, String column) throws SQLException {
            ByteBuffer bytes = ByteBuffer.wrap(row.getBytes(column));
            return new UUID(bytes.getLong(), bytes.getLong());
        }

        @Override
        public Object time(Instant time) {
            return LocalDateTime.ofInstant(time, ZoneOffset.UTC);
        }

        @Override
        public Instant time(ResultSet row, String column) throws SQLException {
            return row.getObject(column, LocalDateTime.class).toInstant(ZoneOffset.UTC);
        }

        @Override
        public String payloadParameter() {
            return ":payload";
        }
    }

    /**
     * {@code UUID}, {@code TIMESTAMP(3)} in UTC, {@code JSON}. H2 cannot look inside its JSON by a path, so the
     * searched fields are columns of their own, written next to it.
     */
    record H2() implements SqlDialect {

        @Override
        public Object id(UUID id) {
            return id;
        }

        @Override
        public UUID id(ResultSet row, String column) throws SQLException {
            return row.getObject(column, UUID.class);
        }

        @Override
        public Object time(Instant time) {
            return LocalDateTime.ofInstant(time, ZoneOffset.UTC);
        }

        @Override
        public Instant time(ResultSet row, String column) throws SQLException {
            return row.getObject(column, LocalDateTime.class).toInstant(ZoneOffset.UTC);
        }

        @Override
        public String payloadParameter() {
            return ":payload FORMAT JSON";
        }

        @Override
        public String payloadColumn() {
            return "CAST(payload AS VARCHAR) AS payload";
        }

        @Override
        public boolean copiesFields() {
            return true;
        }
    }
}
