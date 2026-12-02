package no.einnsyn.backend.entities.apikey;

import static org.junit.jupiter.api.Assertions.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.gson.reflect.TypeToken;
import java.time.LocalDateTime;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.common.authinfo.models.AuthInfo;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.apikey.models.ApiKeyDTO;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.base.BaseService;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ApiKeyControllerTest extends EinnsynControllerTestBase {

  @Test
  void testApiKeyLifecycle() throws Exception {
    var response = post("/enhet/" + journalenhetId + "/underenhet", getEnhetJSON());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    response = post("/enhet/" + enhetDTO.getId() + "/apiKey", getApiKeyJSON());
    var apiKeyDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    assertNotNull(apiKeyDTO.getId());
    assertNotNull(apiKeyDTO.getSecretKey()); // Only visible on creation
    assertEquals("ApiKeyName", apiKeyDTO.getName());
    assertEquals(enhetDTO.getId(), apiKeyDTO.getEnhet().getId());
    assertEquals("write", apiKeyDTO.getAccess());
    assertTrue(apiKeyDTO.getSecretKey().startsWith("secret_write_"));

    response = get("/apiKey/" + apiKeyDTO.getId());
    apiKeyDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    assertNotNull(apiKeyDTO.getId());
    assertEquals("ApiKeyName", apiKeyDTO.getName());
    assertNull(apiKeyDTO.getSecretKey());
    assertEquals(enhetDTO.getId(), apiKeyDTO.getEnhet().getId());

    response = get("/enhet/" + enhetDTO.getId() + "/apiKey");
    var apiKeyListType = new TypeToken<PaginatedList<ApiKeyDTO>>() {}.getType();
    PaginatedList<ApiKeyDTO> apiKeyResultList = gson.fromJson(response.getBody(), apiKeyListType);
    assertNotNull(apiKeyResultList);
    assertNotNull(apiKeyResultList.getItems());
    assertEquals(1, apiKeyResultList.getItems().size());
    apiKeyDTO = apiKeyResultList.getItems().getFirst();
    assertNotNull(apiKeyDTO.getId());
    assertEquals("ApiKeyName", apiKeyDTO.getName());
    assertNull(apiKeyDTO.getSecretKey());

    var updateJSON = getApiKeyJSON();
    updateJSON.put("name", "UpdatedApiKey");
    response = patch("/apiKey/" + apiKeyDTO.getId(), updateJSON);
    apiKeyDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    assertNotNull(apiKeyDTO.getId());
    assertEquals("UpdatedApiKey", apiKeyDTO.getName());
    assertNull(apiKeyDTO.getSecretKey());

    response = delete("/apiKey/" + apiKeyDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    response = get("/apiKey/" + apiKeyDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    response = get("/enhet/" + enhetDTO.getId() + "/apiKey");
    apiKeyResultList = gson.fromJson(response.getBody(), apiKeyListType);
    assertNotNull(apiKeyResultList);
    assertNotNull(apiKeyResultList.getItems());
    assertEquals(0, apiKeyResultList.getItems().size());

    response = delete("/enhet/" + enhetDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @Test
  void testHighVolumeApiKey() throws Exception {
    var highVolumeJSON = getApiKeyJSON();
    highVolumeJSON.put("highVolume", true);

    var response = post("/enhet/" + journalenhetId + "/apiKey", highVolumeJSON);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    response = postAdmin("/enhet/" + journalenhetId + "/apiKey", highVolumeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var highVolumeDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    var highVolumeSecret = highVolumeDTO.getSecretKey();
    assertTrue(highVolumeSecret.startsWith("secret_hv_write_"));

    response = get("/apiKey/" + highVolumeDTO.getId(), highVolumeSecret);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNull(gson.fromJson(response.getBody(), ApiKeyDTO.class).getHighVolume());

    response = post("/enhet/" + journalenhetId + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var standardDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    assertFalse(
        standardDTO.getSecretKey().startsWith(ApiKeyService.HIGH_VOLUME_SECRET_PREFIX + "_"));

    var updateJSON = new JSONObject();
    updateJSON.put("highVolume", true);
    response = patchAdmin("/apiKey/" + standardDTO.getId(), updateJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    updateJSON.put("highVolume", false);
    response = patchAdmin("/apiKey/" + highVolumeDTO.getId(), updateJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    assertEquals(HttpStatus.OK, delete("/apiKey/" + highVolumeDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/apiKey/" + standardDTO.getId()).getStatusCode());
  }

  @Test
  void testPublicApiKey() throws Exception {
    var arkivJSON = getArkivJSON();
    arkivJSON.put("accessibleAfter", LocalDateTime.now().plusDays(2));
    var response = post("/arkiv", arkivJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkivId = gson.fromJson(response.getBody(), ArkivDTO.class).getId();
    assertEquals(HttpStatus.OK, get("/arkiv/" + arkivId).getStatusCode());

    var publicJSON = getApiKeyJSON();
    publicJSON.put("access", "public");
    response = post("/enhet/" + journalenhetId + "/apiKey", publicJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var publicDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    assertEquals("public", publicDTO.getAccess());
    var publicKey = publicDTO.getSecretKey();
    assertTrue(publicKey.startsWith("secret_public_"));

    // The key's Enhet can see the Arkiv, the public key can't
    assertEquals(HttpStatus.NOT_FOUND, get("/arkiv/" + arkivId, publicKey).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, post("/arkiv", getArkivJSON(), publicKey).getStatusCode());

    var authInfo = gson.fromJson(get("/me", publicKey).getBody(), AuthInfo.class);
    assertEquals("ApiKey", authInfo.getType());
    assertEquals(publicDTO.getId(), authInfo.getId());

    var actingAsHeaders = getAuthHeaders(publicKey);
    actingAsHeaders.add("ACTING-AS", journalenhetId);
    response = get("/arkiv/" + arkivId, actingAsHeaders);
    assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());

    var updateJSON = new JSONObject();
    updateJSON.put("access", "write");
    response = patch("/apiKey/" + publicDTO.getId(), updateJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // What deleting the Enhet outside this API leaves behind
    var apiKey = apiKeyRepository.findById(publicDTO.getId()).orElseThrow();
    apiKey.setEnhet(null);
    apiKeyRepository.saveAndFlush(apiKey);
    assertEquals(HttpStatus.UNAUTHORIZED, get("/me", publicKey).getStatusCode());

    assertEquals(HttpStatus.OK, deleteAdmin("/apiKey/" + publicDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkivId).getStatusCode());
  }

  @Test
  void testSecretKeyIsNotLogged() throws Exception {
    var logger = (Logger) LoggerFactory.getLogger(BaseService.class);
    var listAppender = new ListAppender<ILoggingEvent>();
    listAppender.start();
    logger.addAppender(listAppender);

    try {
      var response = post("/enhet/" + journalenhetId + "/apiKey", getApiKeyJSON());
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
      var apiKeyDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);
      var secretKey = apiKeyDTO.getSecretKey();
      assertNotNull(secretKey);

      // The returned secret must be the one the key was created with
      response = get("/apiKey/" + apiKeyDTO.getId(), secretKey);
      assertEquals(HttpStatus.OK, response.getStatusCode());

      assertFalse(
          listAppender.list.isEmpty(),
          "No BaseService log events captured; test would not verify secret redaction");
      for (var event : listAppender.list) {
        assertFalse(event.getFormattedMessage().contains(secretKey), "Secret found in log message");
        var keyValuePairs = event.getKeyValuePairs();
        if (keyValuePairs != null) {
          for (var keyValuePair : keyValuePairs) {
            assertFalse(
                String.valueOf(keyValuePair.value).contains(secretKey),
                "Secret found in log key-value " + keyValuePair.key);
          }
        }
      }

      assertEquals(HttpStatus.OK, delete("/apiKey/" + apiKeyDTO.getId()).getStatusCode());
    } finally {
      logger.detachAppender(listAppender);
    }
  }
}
