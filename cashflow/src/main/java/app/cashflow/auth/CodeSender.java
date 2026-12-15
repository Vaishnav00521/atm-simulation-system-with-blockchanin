package app.cashflow.auth;

import app.cashflow.common.ApiException;
import app.cashflow.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Sends the sign-in code by SMS. Providers differ only in the address, the key and the
 * shape of the request, so those are settings rather than code.
 */
@Component
public class CodeSender {

    private static final Logger log = LoggerFactory.getLogger(CodeSender.class);

    private final AppProperties.Sms sms;
    private final RestClient client;

    public CodeSender(AppProperties properties) {
        this.sms = properties.sms();
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public boolean configured() {
        return !sms.url().isEmpty();
    }

    /** @param phone +91 followed by ten digits */
    public void send(String phone, String code) {
        // Both values are digits only, so they cannot change the shape of the request
        String body = sms.body().replace("{mobile}", phone.substring(1)).replace("{code}", code);
        try {
            var request = client.post().uri(sms.url()).contentType(MediaType.APPLICATION_JSON);
            if (!sms.keyHeader().isEmpty()) {
                request.header(sms.keyHeader(), sms.key());
            }
            String answer = request.body(body).retrieve().body(String.class);
            // Some providers report a failure inside a successful response
            if (!sms.success().isEmpty() && (answer == null || !answer.contains(sms.success()))) {
                log.error("The SMS provider did not confirm a message. Its answer: {}", shorten(answer));
                throw failed();
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            // The exception's message can repeat the request, so only its type is logged
            log.error("The SMS provider could not be reached or refused: {}", e.getClass().getSimpleName());
            throw failed();
        }
    }

    private static String shorten(String text) {
        if (text == null) {
            return "(empty)";
        }
        String hidden = text.replaceAll("\\d{6,}", "…");
        return hidden.length() > 200 ? hidden.substring(0, 200) : hidden;
    }

    private static ApiException failed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "We could not send the code. Try again shortly.");
    }
}
