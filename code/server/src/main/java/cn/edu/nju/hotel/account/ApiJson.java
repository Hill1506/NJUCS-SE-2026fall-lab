package cn.edu.nju.hotel.account;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/** Read the body only after the caller has passed the relevant authentication checks. */
public final class ApiJson {
  private static final ObjectReader READER = new ObjectMapper().readerFor(JsonNode.class)
      .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
      .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  private ApiJson() {}

  public static JsonNode read(HttpServletRequest request) {
    try {
      MediaType type = MediaType.parseMediaType(request.getContentType());
      if (!MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
          || (type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset()))) {
        throw new AuthException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE");
      }
    } catch (IllegalArgumentException ex) {
      throw new AuthException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE");
    }
    try (var input = new InputStreamReader(request.getInputStream(), StandardCharsets.UTF_8.newDecoder())) {
      return READER.readValue(input);
    } catch (IOException ex) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_JSON");
    }
  }
}
