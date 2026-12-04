package no.novari.flyt.authorization.legacy

import no.novari.flyt.authorization.client.ClientAuthorization
import no.novari.flyt.authorization.client.ClientAuthorizationService
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.config.TopicConfig
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The Kafka request/reply from fint-kafka, kept for altinn-gateway, digisak-gateway and vigo-gateway, which still ask
 * for a client's source application over Kafka. Same topic, topic config and consumer group as before. Remove it, the
 * topic and the consumer group with FFS-2400 when the three gateways use HTTP.
 */
@Configuration
class LegacyClientAuthorizationRequestTopicConfiguration {
    @Bean
    fun legacyClientAuthorizationRequestTopic(
        @Value("\${novari.kafka.topic.org-id}") orgId: String,
        @Value("\${novari.kafka.topic.domain-context}") domainContext: String,
        @Value("\${novari.kafka.topic.default-replicas:2}") replicas: Int,
    ): NewTopic =
        TopicBuilder
            .name("$orgId.$domainContext.request.authorization.by.client-id")
            .partitions(1)
            .replicas(replicas)
            .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
            .config(TopicConfig.RETENTION_MS_CONFIG, Duration.ofMinutes(10).toMillis().toString())
            .config(TopicConfig.SEGMENT_MS_CONFIG, Duration.ofHours(6).toMillis().toString())
            .build()
}

@Component
class LegacyClientAuthorizationReplier(
    private val clientAuthorizationService: ClientAuthorizationService,
    private val kafkaTemplate: KafkaTemplate<String, Any>,
    private val jsonMapper: JsonMapper,
) {
    /** The request is the client ID as a JSON string. Unknown clients get `authorized = false`, as before. */
    @KafkaListener(topics = ["#{@legacyClientAuthorizationRequestTopic.name()}"])
    fun reply(request: ConsumerRecord<String, String>) {
        val clientId = jsonMapper.readValue<String>(request.value())
        val authorization =
            clientAuthorizationService.find(clientId) ?: ClientAuthorization(authorized = false, clientId = clientId)
        // Wait for Kafka, so a failed reply goes to the listener's error handling instead of the request being acknowledged.
        kafkaTemplate.send(replyTo(request, authorization)).get(REPLY_SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }
}

/** A reply as fint-kafka's `ReplyingKafkaTemplate` expects it: to the request's reply topic, with its correlation ID. */
internal fun replyTo(
    request: ConsumerRecord<String, String>,
    value: Any?,
): ProducerRecord<String, Any> =
    ProducerRecord<String, Any>(
        String(request.headers().lastHeader(KafkaHeaders.REPLY_TOPIC).value()),
        null,
        request.key(),
        value,
    ).apply {
        headers().add(KafkaHeaders.CORRELATION_ID, request.headers().lastHeader(KafkaHeaders.CORRELATION_ID).value())
    }

private const val REPLY_SEND_TIMEOUT_SECONDS = 10L
