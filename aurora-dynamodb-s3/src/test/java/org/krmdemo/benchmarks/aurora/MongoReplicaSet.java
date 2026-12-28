package org.krmdemo.benchmarks.aurora;

import com.mongodb.ConnectionString;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.testcontainers.containers.GenericContainer;

import java.util.List;

/**
 * A {@code mongod} in Docker that knows transactions, which a single server does not: a replica set of one. For
 * the tests of the Firestore target, whose update is a transaction.
 */
final class MongoReplicaSet implements AutoCloseable {

    private final GenericContainer<?> mongod = new GenericContainer<>("mongo:8.0").withExposedPorts(27017)
            .withCommand("--replSet", "rs0");

    MongoReplicaSet() throws InterruptedException {
        mongod.start();
        try (MongoClient client = MongoClients.create(url(""))) {
            client.getDatabase("admin").runCommand(new Document("replSetInitiate", new Document("_id", "rs0")
                    .append("members", List.of(new Document("_id", 0).append("host", "localhost:27017")))));
            for (int i = 0; i < 100; i++) {
                if (Boolean.TRUE.equals(client.getDatabase("admin").runCommand(new Document("hello", 1)).getBoolean("isWritablePrimary"))) {
                    return;
                }
                Thread.sleep(200);
            }
            throw new IllegalStateException("the replica set has no primary");
        } catch (RuntimeException | InterruptedException e) {
            mongod.stop();
            throw e;
        }
    }

    ConnectionString url(String database) {
        return new ConnectionString("mongodb://" + mongod.getHost() + ":" + mongod.getMappedPort(27017) + "/" + database
                + "?directConnection=true");
    }

    @Override
    public void close() {
        mongod.stop();
    }
}
