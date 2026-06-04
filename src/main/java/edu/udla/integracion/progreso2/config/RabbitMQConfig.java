package edu.udla.integracion.progreso2.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;

import static java.net.http.HttpClient.Version.HTTP_1_1;

/**
 * Declara colas, exchange y bindings de RabbitMQ.
 * Usa la Management HTTP API para garantizar la declaración independiente
 * del estado de la conexión AMQP.
 */
@Configuration
public class RabbitMQConfig {

    private static final Logger LOG = LoggerFactory.getLogger(RabbitMQConfig.class);

    @Value("${app.rabbitmq.billing-queue}")
    private String billingQueueName;

    @Value("${app.rabbitmq.exchange}")
    private String exchangeName;

    @Value("${app.rabbitmq.notifications-queue}")
    private String notificationsQueueName;

    @Value("${app.rabbitmq.analytics-queue}")
    private String analyticsQueueName;

    @Value("${spring.rabbitmq.username:guest}")
    private String rmqUser;

    @Value("${spring.rabbitmq.password:guest}")
    private String rmqPass;

    // ── Beans Spring AMQP (para RabbitTemplate y tipado fuerte) ───────────

    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    @Bean
    public Queue billingQueue() {
        return QueueBuilder.durable(billingQueueName).build();
    }

    @Bean
    public Queue notificationsQueue() {
        return QueueBuilder.durable(notificationsQueueName).build();
    }

    @Bean
    public Queue analyticsQueue() {
        return QueueBuilder.durable(analyticsQueueName).build();
    }

    @Bean
    public FanoutExchange appointmentsExchange() {
        return ExchangeBuilder.fanoutExchange(exchangeName).durable(true).build();
    }

    @Bean
    public Binding bindingNotifications(Queue notificationsQueue, FanoutExchange appointmentsExchange) {
        return BindingBuilder.bind(notificationsQueue).to(appointmentsExchange);
    }

    @Bean
    public Binding bindingAnalytics(Queue analyticsQueue, FanoutExchange appointmentsExchange) {
        return BindingBuilder.bind(analyticsQueue).to(appointmentsExchange);
    }

    // ── Declaración explícita vía Management HTTP API al arrancar ──────────

    /**
     * Declara la infraestructura RabbitMQ usando la Management HTTP API.
     * Esto garantiza que las colas, el exchange fanout y los bindings existan
     * antes de que llegue el primer mensaje, independientemente del estado
     * de la conexión AMQP interna.
     */
    @Bean
    public ApplicationRunner initRabbitInfrastructure() {
        return args -> {
            String auth = Base64.getEncoder()
                    .encodeToString((rmqUser + ":" + rmqPass).getBytes());
            // Usamos localhost:15672 que Docker redirige al contenedor rabbit@3d6d226dee10
            String baseUrl = "http://localhost:15672/api";
            HttpClient http = HttpClient.newBuilder().version(HTTP_1_1).build();

            try {
                // RF2: cola Point-to-Point para facturación
                put(http, auth, baseUrl + "/queues/%2F/" + billingQueueName,
                    "{\"durable\":true,\"auto_delete\":false,\"arguments\":{}}");

                // RF3: exchange fanout para Pub/Sub
                put(http, auth, baseUrl + "/exchanges/%2F/" + exchangeName,
                    "{\"type\":\"fanout\",\"durable\":true,\"auto_delete\":false,\"arguments\":{}}");

                // RF3: colas suscriptoras
                put(http, auth, baseUrl + "/queues/%2F/" + notificationsQueueName,
                    "{\"durable\":true,\"auto_delete\":false,\"arguments\":{}}");
                put(http, auth, baseUrl + "/queues/%2F/" + analyticsQueueName,
                    "{\"durable\":true,\"auto_delete\":false,\"arguments\":{}}");

                // RF3: bindings fanout → colas suscriptoras
                post(http, auth,
                     baseUrl + "/bindings/%2F/e/" + exchangeName + "/q/" + notificationsQueueName,
                     "{\"routing_key\":\"\",\"arguments\":{}}");
                post(http, auth,
                     baseUrl + "/bindings/%2F/e/" + exchangeName + "/q/" + analyticsQueueName,
                     "{\"routing_key\":\"\",\"arguments\":{}}");

                LOG.info("RabbitMQ — infraestructura declarada correctamente via Management API");
                LOG.info("  Cola P2P (RF2):   {}", billingQueueName);
                LOG.info("  Exchange Fanout:  {} → {}, {}",
                        exchangeName, notificationsQueueName, analyticsQueueName);

            } catch (Exception e) {
                LOG.error("Error al declarar infraestructura RabbitMQ: {}", e.getMessage());
            }
        };
    }

    // ── Helpers HTTP ───────────────────────────────────────────────────────

    private void put(HttpClient http, String auth, String url, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Basic " + auth)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        int code = resp.statusCode();
        if (code == 201 || code == 204) {
            LOG.debug("PUT {} → {}", url, code);
        } else if (code == 200) {
            LOG.debug("PUT {} → {} (ya existía)", url, code);
        } else {
            LOG.warn("PUT {} → {} body={}", url, code, resp.body());
        }
    }

    private void post(HttpClient http, String auth, String url, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Basic " + auth)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        int code = resp.statusCode();
        if (code == 201 || code == 204 || code == 200) {
            LOG.debug("POST {} → {}", url, code);
        } else {
            LOG.warn("POST {} → {} body={}", url, code, resp.body());
        }
    }
}
