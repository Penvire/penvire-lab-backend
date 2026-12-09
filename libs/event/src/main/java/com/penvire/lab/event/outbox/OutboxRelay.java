package com.penvire.lab.event.outbox;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.common.annotation.Identifier;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;

/** Polls unpublished outbox rows and sends them to Kafka in creation order (ADR 0004, ADR 0005). */
@Singleton
public class OutboxRelay {

  private static final int BATCH_SIZE = 100;
  private static final Duration RETENTION = Duration.ofDays(7);

  private final OutboxEventRepository outbox;
  private final Clock clock;
  private final Producer<String, byte[]> producer;

  public OutboxRelay(
      OutboxEventRepository outbox,
      Clock clock,
      @Identifier("default-kafka-broker") Map<String, Object> kafkaConfig) {
    this.outbox = outbox;
    this.clock = clock;

    Map<String, Object> config = new HashMap<>(kafkaConfig);
    config.put(ProducerConfig.ACKS_CONFIG, "all");
    config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
    config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000);
    config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000);
    config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000);
    this.producer = new KafkaProducer<>(config, new StringSerializer(), new ByteArraySerializer());
  }

  @Scheduled(
      every = "${penvire.event.relay.interval:1s}",
      concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
  @Transactional
  void relay() {
    if (!outbox.tryBecomeRelay()) {
      return;
    }

    for (OutboxEventEntity row : outbox.lockUnpublished(BATCH_SIZE)) {
      try {
        producer.send(OutboxRecords.toRecord(row)).get();
      } catch (ExecutionException e) {
        Log.warnf(
            e.getCause(), "Could not send event %s to %s; retrying next run", row.id, row.topic);
        return;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }

      row.publishedAt = clock.instant();
    }
  }

  @Scheduled(every = "1h", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
  @Transactional
  void deletePublished() {
    outbox.deletePublishedBefore(clock.instant().minus(RETENTION));
  }

  @PreDestroy
  void close() {
    producer.close(Duration.ofSeconds(5));
  }
}
