package no.novari.flyt.authorization.legacy

import no.novari.flyt.authorization.support.SecurityHttpTest
import no.novari.flyt.security.SourceApplication
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * A request as altinn-gateway, digisak-gateway and vigo-gateway send it through fint-kafka: JSON on the request topic,
 * with the reply topic and correlation ID set by `ReplyingKafkaTemplate`. The reply must be the JSON they read.
 */
class LegacyClientAuthorizationReplyTest : SecurityHttpTest() {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
        $ALTINN_CLIENT  | {"authorized":true,"clientId":"$ALTINN_CLIENT","sourceApplicationId":$ALTINN_ID}
        unknown-client  | {"authorized":false,"clientId":"unknown-client","sourceApplicationId":null}""",
    )
    fun `replies with the client's source application`(
        clientId: String,
        expectedReply: String,
    ) {
        val reply =
            requester
                .sendAndReceive(ProducerRecord(REQUEST_TOPIC, "\"$clientId\""))
                .get(30, TimeUnit.SECONDS)

        assertEquals(expectedReply, reply.value())
    }

    companion object {
        private const val ALTINN_CLIENT = "altinn-client"
        private const val ALTINN_ID = 5L
        private const val REQUEST_TOPIC = "fintlabs-no.flyt.request.authorization.by.client-id"
        private const val REPLY_TOPIC = "fintlabs-no.flyt.reply.test-gateway"

        private val kafka = KafkaContainer("apache/kafka:3.9.1").apply { start() }

        private val requester by lazy {
            val replies =
                ConcurrentMessageListenerContainer(
                    DefaultKafkaConsumerFactory<String, String>(
                        mapOf(
                            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
                            ConsumerConfig.GROUP_ID_CONFIG to "test-gateway",
                            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
                        ),
                        StringDeserializer(),
                        StringDeserializer(),
                    ),
                    ContainerProperties(REPLY_TOPIC),
                )
            ReplyingKafkaTemplate(
                DefaultKafkaProducerFactory<String, String>(
                    mapOf(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers),
                    StringSerializer(),
                    StringSerializer(),
                ),
                replies,
            ).apply {
                setDefaultReplyTimeout(Duration.ofSeconds(30))
                start()
            }
        }

        @JvmStatic
        @DynamicPropertySource
        fun kafkaProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers)
            registry.add("spring.kafka.admin.auto-create") { true }
            registry.add("novari.kafka.topic.default-replicas") { 1 }
            registry.add("spring.kafka.listener.auto-startup") { true }
            registry.add(SourceApplication.ALTINN.clientIdProperty) { ALTINN_CLIENT }
        }

        @JvmStatic
        @AfterAll
        fun stopRequester() = requester.stop()
    }
}
