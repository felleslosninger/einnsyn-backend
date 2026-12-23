package no.einnsyn.backend.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.authentication.bruker.models.TokenResponse;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.bruker.models.BrukerDTO;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import no.einnsyn.backend.entities.lagretsoek.models.LagretSoekDTO;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import org.awaitility.Awaitility;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class LagretSoekSubscriptionTest extends EinnsynControllerTestBase {

  @Autowired TaskTestService taskTestService;

  ArkivDTO arkivDTO;
  ArkivdelDTO arkivdelDTO;
  BrukerDTO brukerDTO;
  String accessToken;

  @BeforeAll
  public void setup() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);

    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);

    // Create user
    var brukerJSON = getBrukerJSON();
    response = post("/bruker", brukerJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    brukerDTO = gson.fromJson(response.getBody(), BrukerDTO.class);
    var brukerObj = brukerService.find(brukerDTO.getId());

    // Activate user
    response = patch("/bruker/" + brukerDTO.getId() + "/activate/" + brukerObj.getSecret());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Get token
    var loginRequest = new JSONObject();
    loginRequest.put("username", brukerDTO.getEmail());
    loginRequest.put("password", brukerJSON.getString("password"));
    response = post("/auth/token", loginRequest);
    var tokenResponse = gson.fromJson(response.getBody(), TokenResponse.class);
    accessToken = tokenResponse.getToken();

    // Reset mail mocks (Creating user has sent mail)
    resetMail();
  }

  @AfterAll
  public void tearDown() throws Exception {
    delete("/arkiv/" + arkivDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, get("/arkiv/" + arkivDTO.getId()).getStatusCode());

    deleteAdmin("/bruker/" + brukerDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/bruker/" + brukerDTO.getId()).getStatusCode());
  }

  @SuppressWarnings("unchecked")
  @Test
  void testMatchingLagretSoek() throws Exception {
    // Create a LagretSoek
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekDTO = gson.fromJson(response.getBody(), LagretSoekDTO.class);

    // Await until indexed
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();

    // Refresh percolator index
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // No emails should have been sent
    verify(javaMailSender, never()).send(any(MimeMessage.class));

    // Add a saksmappe with a title that matches the LagretSoek ("foo")
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("offentligTittel", "foo");
    saksmappeJSON.put("offentligTittelSensitiv", "foo");
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // Await until indexed
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();

    // Should have saved one hit
    assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId()));
    var lagretSoekHitIds = taskTestService.getLagretSoekHitIds(lagretSoekDTO.getId());
    assertEquals(1, lagretSoekHitIds.size());

    // Should send one mail after calling notifyLagretSoek()
    taskTestService.notifyLagretSoek();
    Awaitility.await()
        .untilAsserted(() -> verify(javaMailSender, times(1)).send(any(MimeMessage.class)));

    // Should have reset saved hits
    assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId()));
    var updatedLagretSoekHitIds = taskTestService.getLagretSoekHitIds(lagretSoekDTO.getId());
    assertEquals(0, updatedLagretSoekHitIds.size());

    // Delete the Saksmappe
    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete the LagretSoek
    response = delete("/lagretSoek/" + lagretSoekDTO.getId(), accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @SuppressWarnings("unchecked")
  @Test
  void testMatchingLagretSoekMoetemappeAndMoetesak() throws Exception {
    // Create a LagretSoek
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekDTO = gson.fromJson(response.getBody(), LagretSoekDTO.class);

    // Await until indexed
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();

    // Refresh percolator index
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // Add a matching moetemappe (getMoetemappeJSON() creates a Moetemappe with a Moetesak)
    var moetemappeJSON = getMoetemappeJSON();
    moetemappeJSON.put("offentligTittel", "foo");
    moetemappeJSON.put("offentligTittelSensitiv", "foo");
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", moetemappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);

    // Await until indexed
    Awaitility.await().untilAsserted(() -> verify(esClient, times(2)).index(any(Function.class)));
    resetEs();

    // Should have saved two hits
    assertEquals(2, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId()));
    var lagretSoekHitIds = taskTestService.getLagretSoekHitIds(lagretSoekDTO.getId());
    assertEquals(2, lagretSoekHitIds.size());

    // Should send one mail after calling notifyLagretSoek()
    taskTestService.notifyLagretSoek();
    Awaitility.await()
        .untilAsserted(() -> verify(javaMailSender, times(1)).send(any(MimeMessage.class)));

    // Should have reset saved hits
    assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId()));
    var updatedLagretSoekHitIds = taskTestService.getLagretSoekHitIds(lagretSoekDTO.getId());
    assertEquals(0, updatedLagretSoekHitIds.size());

    // Delete the Moetemappe
    response = delete("/moetemappe/" + moetemappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete the LagretSoek
    response = delete("/lagretSoek/" + lagretSoekDTO.getId(), accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @SuppressWarnings("unchecked")
  @Test
  void testMatchingLagretSoekBySaksmappe() throws Exception {
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var otherSaksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    Awaitility.await().untilAsserted(() -> verify(esClient, times(2)).index(any(Function.class)));
    resetEs();

    // Create a LagretSoek that follows the first Saksmappe
    var lagretSoekJSON = getLagretSoekJSON();
    lagretSoekJSON.put(
        "searchParameters",
        new JSONObject().put("saksmappe", new JSONArray().put(saksmappeDTO.getId())));
    response = post("/bruker/" + brukerDTO.getId() + "/lagretSoek", lagretSoekJSON, accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekDTO = gson.fromJson(response.getBody(), LagretSoekDTO.class);
    Awaitility.await().untilAsserted(() -> verify(esClient, times(1)).index(any(Function.class)));
    resetEs();
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // A Journalpost in the other Saksmappe doesn't match
    response =
        post("/saksmappe/" + otherSaksmappeDTO.getId() + "/journalpost", getJournalpostJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    Awaitility.await().untilAsserted(() -> verify(esClient, times(2)).index(any(Function.class)));
    resetEs();
    assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId()));

    // A Journalpost in the followed Saksmappe matches
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", getJournalpostJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    Awaitility.await()
        .untilAsserted(
            () -> assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekDTO.getId())));

    response = delete("/lagretSoek/" + lagretSoekDTO.getId(), accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/saksmappe/" + otherSaksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @SuppressWarnings("unchecked")
  @Test
  void testReindexDocumentThatTurnsAccessible() throws Exception {
    // Add Arkiv, Saksmappe with Journalposts that is not accessible
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);

    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);

    // Create a LagretSoek (by default, the query is "foo")
    response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekDTO = gson.fromJson(response.getBody(), LagretSoekDTO.class);

    // Create a Saksmappe and Journalpost that will match "foo", but is not accessible until 2
    // seconds from now
    var accessibleAfter = ZonedDateTime.now().plusSeconds(2).toString();
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("accessibleAfter", accessibleAfter);
    journalpostJSON.put("offentligTittelSensitiv", "foo");
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("journalpost", new JSONArray().put(journalpostJSON));
    saksmappeJSON.put("accessibleAfter", accessibleAfter);
    saksmappeJSON.put("offentligTittelSensitiv", "foo");
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostDTO = getJournalpostList(saksmappeDTO.getId()).getItems().getFirst();

    // Await until indexed twice (journalpost + saksmappe)
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(2)).index(any(Function.class)));
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // Notify lagret soek (shouldn't notify anything yet)
    taskTestService.notifyLagretSoek();

    // Wait until journalpost is accessible (after 2 seconds)
    Awaitility.await()
        .untilAsserted(() -> {
          var response2 = getAnon("/journalpost/" + journalpostDTO.getId());
          assertEquals(HttpStatus.OK, response2.getStatusCode());
        });

    // No emails should have been sent
    verify(javaMailSender, never()).send(any(MimeMessage.class));

    // Trigger reindex and notify
    taskTestService.updateOutdatedDocuments();
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(2)).index(any(Function.class)));
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // An email should have been sent
    Awaitility.await()
        .untilAsserted(() -> {
          taskTestService.notifyLagretSoek();
          verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        });

    // Delete lagret sak
    response = delete("/lagretSoek/" + lagretSoekDTO.getId(), accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete arkiv (and contents)
    response = delete("/arkiv/" + arkivDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @SuppressWarnings("unchecked")
  @Test
  void testMaxHitCount() throws Exception {
    // Create a LagretSoek
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekDTO = gson.fromJson(response.getBody(), LagretSoekDTO.class);
    var lagretSoekId = lagretSoekDTO.getId();
    var lagretSoekHitIds = taskTestService.getLagretSoekHitIds(lagretSoekId);
    assertEquals(0, lagretSoekHitIds.size());

    Awaitility.await().untilAsserted(() -> verify(esClient, times(1)).index(any(Function.class)));
    esClient.indices().refresh(r -> r.index(percolatorIndex));
    resetEs();

    // Add saksmappe for matching Journalposts
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var saksmappeId = saksmappeDTO.getId();

    Awaitility.await().untilAsserted(() -> verify(esClient, times(1)).index(any(Function.class)));
    resetEs();

    // Add 101 matching saksmappe
    for (var i = 0; i < 105; i++) {
      var journalpostJSON = getJournalpostJSON();
      journalpostJSON.put("offentligTittel", "foo");
      journalpostJSON.put("offentligTittelSensitiv", "foo");
      response = post("/saksmappe/" + saksmappeId + "/journalpost", journalpostJSON);
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
    }

    // Await until indexed ((journalpost + saksmappe) * 105)
    Awaitility.await().untilAsserted(() -> verify(esClient, times(210)).index(any(Function.class)));

    // Should have saved 101 hits (100+)
    assertEquals(101, taskTestService.getLagretSoekHitCount(lagretSoekId));

    // Notify lagret soek
    taskTestService.notifyLagretSoek();

    // Capture one sent email
    Awaitility.await()
        .untilAsserted(() -> verify(javaMailSender, times(1)).send(any(MimeMessage.class)));

    // Delete lagret soek
    response = delete("/lagretSoek/" + lagretSoekId, accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete saksmappe
    response = delete("/saksmappe/" + saksmappeId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  /**
   * Documents that turn accessible together are matched by parallel reindexers, which add hits to
   * the same LagretSoek at once. None of the hits may be lost.
   */
  @SuppressWarnings("unchecked")
  @Test
  void testDocumentsTurningAccessibleTogetherAreCountedOnEveryLagretSoek() throws Exception {
    var lagretSoekIds = new ArrayList<String>();
    for (var i = 0; i < 5; i++) {
      var response =
          post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
      lagretSoekIds.add(gson.fromJson(response.getBody(), LagretSoekDTO.class).getId());
    }
    Awaitility.await().untilAsserted(() -> verify(esClient, times(5)).index(any(Function.class)));
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // Journalposts matching "foo", that are not accessible until 3 seconds from now
    var accessibleAfter = ZonedDateTime.now().plusSeconds(3).toString();
    var journalpostList = new JSONArray();
    for (var i = 0; i < 30; i++) {
      var journalpostJSON = getJournalpostJSON();
      journalpostJSON.put("offentligTittel", "foo");
      journalpostJSON.put("offentligTittelSensitiv", "foo");
      journalpostJSON.put("accessibleAfter", accessibleAfter);
      journalpostList.put(journalpostJSON);
    }
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("accessibleAfter", accessibleAfter);
    saksmappeJSON.put("journalpost", journalpostList);
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostDTO = getJournalpostList(saksmappeDTO.getId()).getItems().getFirst();
    awaitSideEffects();

    // Wait until the journalposts are accessible, and let the reindexer match them
    Awaitility.await()
        .untilAsserted(() -> {
          var journalpostResponse = getAnon("/journalpost/" + journalpostDTO.getId());
          assertEquals(HttpStatus.OK, journalpostResponse.getStatusCode());
        });
    taskTestService.updateOutdatedDocuments();

    // Every LagretSoek has counted every journalpost, and cached the first ten
    for (var lagretSoekId : lagretSoekIds) {
      assertEquals(30, taskTestService.getLagretSoekHitCount(lagretSoekId));
      assertEquals(10, taskTestService.getLagretSoekHitIds(lagretSoekId).size());
    }

    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    for (var lagretSoekId : lagretSoekIds) {
      response = delete("/lagretSoek/" + lagretSoekId, accessToken);
      assertEquals(HttpStatus.OK, response.getStatusCode());
    }
  }

  /**
   * An index scheduled before a document turned accessible can run after it did, on a busy server.
   * It must not match the document, since the reindexer then matches it as newly accessible.
   */
  @SuppressWarnings("unchecked")
  @Test
  void testLateIndexDoesNotCountDocumentTwice() throws Exception {
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekId = gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    var accessibleAfter = ZonedDateTime.now().plusSeconds(3);
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("offentligTittel", "foo");
    journalpostJSON.put("offentligTittelSensitiv", "foo");
    journalpostJSON.put("accessibleAfter", accessibleAfter.toString());
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("accessibleAfter", accessibleAfter.toString());
    saksmappeJSON.put("journalpost", new JSONArray().put(journalpostJSON));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    // The timestamp a side-effect index of this request is scheduled with
    var scheduledAt = Instant.now();
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostId = getJournalpostList(saksmappeDTO.getId()).getItems().getFirst().getId();
    awaitSideEffects();

    Awaitility.await().until(() -> ZonedDateTime.now().isAfter(accessibleAfter));
    journalpostService.index(journalpostId, scheduledAt);
    taskTestService.updateOutdatedDocuments();
    assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));

    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/lagretSoek/" + lagretSoekId, accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  /**
   * A Journalpost turns accessible with its Saksmappe, when that is later than its own
   * accessibleAfter. An index after that must match it.
   */
  @SuppressWarnings("unchecked")
  @Test
  void testJournalpostTurningAccessibleWithSaksmappeIsCounted() throws Exception {
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekId = gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    // The Journalpost has no accessibleAfter of its own, so it is accessible from now
    var accessibleAfter = ZonedDateTime.now().plusSeconds(3);
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("offentligTittel", "foo");
    journalpostJSON.put("offentligTittelSensitiv", "foo");
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("accessibleAfter", accessibleAfter.toString());
    saksmappeJSON.put("journalpost", new JSONArray().put(journalpostJSON));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostId = getJournalpostList(saksmappeDTO.getId()).getItems().getFirst().getId();
    awaitSideEffects();
    assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekId));

    // Reindexed after the Saksmappe turned accessible, e.g. when the Saksmappe is updated
    Awaitility.await().until(() -> ZonedDateTime.now().isAfter(accessibleAfter));
    journalpostService.index(journalpostId, Instant.now());
    assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));

    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/lagretSoek/" + lagretSoekId, accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  /**
   * The reindexer can get the same ID twice, and index both at once. Only one of them may match the
   * document as newly accessible.
   */
  @SuppressWarnings("unchecked")
  @Test
  void testConcurrentIndexesCountDocumentOnce() throws Exception {
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lagretSoekId = gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();
    esClient.indices().refresh(r -> r.index(percolatorIndex));

    var accessibleAfter = ZonedDateTime.now().plusSeconds(3);
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("offentligTittel", "foo");
    journalpostJSON.put("offentligTittelSensitiv", "foo");
    journalpostJSON.put("accessibleAfter", accessibleAfter.toString());
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("accessibleAfter", accessibleAfter.toString());
    saksmappeJSON.put("journalpost", new JSONArray().put(journalpostJSON));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostId = getJournalpostList(saksmappeDTO.getId()).getItems().getFirst().getId();
    awaitSideEffects();
    Awaitility.await().until(() -> ZonedDateTime.now().isAfter(accessibleAfter));

    // Hold both indexes at the Elasticsearch request, when both have read lastIndexed
    var indexers = ConcurrentHashMap.<Thread>newKeySet();
    var barrier = new CyclicBarrier(2);
    doAnswer(
            invocation -> {
              if (indexers.contains(Thread.currentThread())) {
                barrier.await(10, TimeUnit.SECONDS);
              }
              return invocation.callRealMethod();
            })
        .when(esClient)
        .index(any(Function.class));
    var startTime = Instant.now();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var futures = new ArrayList<Future<?>>();
      for (var i = 0; i < 2; i++) {
        futures.add(
            executor.submit(() -> {
              indexers.add(Thread.currentThread());
              journalpostService.index(journalpostId, startTime);
            }));
      }
      for (var future : futures) {
        future.get(30, TimeUnit.SECONDS);
      }
    } finally {
      resetEs();
    }
    taskTestService.updateOutdatedDocuments();
    assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));

    response = delete("/saksmappe/" + saksmappeDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/lagretSoek/" + lagretSoekId, accessToken);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  private EnhetDTO createVerifiedKommune() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("parent", rootEnhetId);
    enhetJSON.put("verified", true);
    var response = postAdmin("/enhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    return gson.fromJson(response.getBody(), EnhetDTO.class);
  }

  /** Replaces the parents journalenhet is linked to. */
  private void linkJournalenhet(String... parentIds) throws Exception {
    var response = getAdmin("/enhet/" + journalenhetId + "/linkedParent");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var links = new JSONObject(response.getBody()).getJSONArray("items");
    for (var i = 0; i < links.length(); i++) {
      var linkId = links.getJSONObject(i).getString("id");
      assertEquals(HttpStatus.OK, deleteAdmin("/enhetLink/" + linkId).getStatusCode());
    }
    for (var parentId : parentIds) {
      response =
          postAdmin(
              "/enhet/" + journalenhetId + "/linkedParent",
              new JSONObject().put("parent", parentId));
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
    }
    resetEs();
  }

  private String createSaksmappeFoo() throws Exception {
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("offentligTittel", "foo");
    saksmappeJSON.put("offentligTittelSensitiv", "foo");
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();
    return gson.fromJson(response.getBody(), SaksmappeDTO.class).getId();
  }

  @SuppressWarnings("unchecked")
  @Test
  void testLagretSoekOnLinkedEnhetMatchesDocumentsFromLinkingEnhet() throws Exception {
    var kommune = createVerifiedKommune();
    var saksmappeIds = new ArrayList<String>();
    String lagretSoekId = null;
    try {
      // A LagretSoek on the municipality, saved before journalenhet links to it
      var lagretSoekJSON = getLagretSoekJSON();
      lagretSoekJSON
          .getJSONObject("searchParameters")
          .put("administrativEnhet", new JSONArray(List.of(kommune.getId())));
      var response =
          post("/bruker/" + brukerDTO.getId() + "/lagretSoek", lagretSoekJSON, accessToken);
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
      lagretSoekId = gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
      Awaitility.await()
          .untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
      resetEs();
      esClient.indices().refresh(r -> r.index(percolatorIndex));

      // Not linked yet: no hit
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekId));

      // Linked: match
      linkJournalenhet(kommune.getId());
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));

      // Unlinked again: no new hit
      linkJournalenhet();
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));
    } finally {
      linkJournalenhet();
      for (var saksmappeId : saksmappeIds) {
        delete("/saksmappe/" + saksmappeId);
      }
      if (lagretSoekId != null) {
        delete("/lagretSoek/" + lagretSoekId, accessToken);
      }
      deleteAdmin("/enhet/" + kommune.getId());
    }
  }

  /** Saves a LagretSoek with the given pairs of parameter and Enhet id. */
  private String saveLagretSoek(String... parametersAndEnhetIds) throws Exception {
    var lagretSoekJSON = getLagretSoekJSON();
    for (var i = 0; i < parametersAndEnhetIds.length; i += 2) {
      lagretSoekJSON
          .getJSONObject("searchParameters")
          .put(parametersAndEnhetIds[i], new JSONArray(List.of(parametersAndEnhetIds[i + 1])));
    }
    var response =
        post("/bruker/" + brukerDTO.getId() + "/lagretSoek", lagretSoekJSON, accessToken);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    Awaitility.await().untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));
    resetEs();
    esClient.indices().refresh(r -> r.index(percolatorIndex));
    return gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
  }

  @SuppressWarnings("unchecked")
  @Test
  void testLagretSoekSavedWhileLinkedFollowsRemovedLink() throws Exception {
    var kommune = createVerifiedKommune();
    var saksmappeIds = new ArrayList<String>();
    String lagretSoekId = null;
    try {
      linkJournalenhet(kommune.getId());
      lagretSoekId = saveLagretSoek("administrativEnhet", kommune.getId());

      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));

      // Unlinked: no new hit
      linkJournalenhet();
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));
    } finally {
      linkJournalenhet();
      for (var saksmappeId : saksmappeIds) {
        delete("/saksmappe/" + saksmappeId);
      }
      if (lagretSoekId != null) {
        delete("/lagretSoek/" + lagretSoekId, accessToken);
      }
      deleteAdmin("/enhet/" + kommune.getId());
    }
  }

  /** As in search, excluding one owner keeps the documents linked to another owner. */
  @SuppressWarnings("unchecked")
  @Test
  void testLagretSoekExcludingOneOwnerMatchesLikeSearch() throws Exception {
    var kommune = createVerifiedKommune();
    var otherKommune = createVerifiedKommune();
    var saksmappeIds = new ArrayList<String>();
    String lagretSoekId = null;
    try {
      lagretSoekId =
          saveLagretSoek(
              "administrativEnhet",
              kommune.getId(),
              "excludeAdministrativEnhet",
              otherKommune.getId());

      // Not linked: no hit
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(0, taskTestService.getLagretSoekHitCount(lagretSoekId));

      // Linked to both: hit
      linkJournalenhet(kommune.getId(), otherKommune.getId());
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));
    } finally {
      linkJournalenhet();
      for (var saksmappeId : saksmappeIds) {
        delete("/saksmappe/" + saksmappeId);
      }
      if (lagretSoekId != null) {
        delete("/lagretSoek/" + lagretSoekId, accessToken);
      }
      deleteAdmin("/enhet/" + kommune.getId());
      deleteAdmin("/enhet/" + otherKommune.getId());
    }
  }

  @SuppressWarnings("unchecked")
  @Test
  void testLegacyLagretSoekOnLinkedEnhetMatchesDocumentsFromLinkingEnhet() throws Exception {
    var kommune = createVerifiedKommune();
    var kommuneIri = enhetRepository.findById(kommune.getId()).orElseThrow().getIri();
    var saksmappeIds = new ArrayList<String>();
    String lagretSoekId = null;
    try {
      var response =
          post("/bruker/" + brukerDTO.getId() + "/lagretSoek", getLagretSoekJSON(), accessToken);
      assertEquals(HttpStatus.CREATED, response.getStatusCode());
      lagretSoekId = gson.fromJson(response.getBody(), LagretSoekDTO.class).getId();
      Awaitility.await()
          .untilAsserted(() -> verify(esClient, atLeast(1)).index(any(Function.class)));

      // Replace the percolator query with one like the old API saves: a term on the IRI of the
      // municipality in arkivskaperTransitive
      var id = lagretSoekId;
      esClient.index(i ->
          i.index(percolatorIndex)
              .id(id)
              .document(
                  Map.of(
                      "abonnement_type",
                      "søk",
                      "query",
                      Map.of("term", Map.of("arkivskaperTransitive", kommuneIri)))));
      esClient.indices().refresh(r -> r.index(percolatorIndex));
      resetEs();

      linkJournalenhet(kommune.getId());
      saksmappeIds.add(createSaksmappeFoo());
      assertEquals(1, taskTestService.getLagretSoekHitCount(lagretSoekId));
    } finally {
      linkJournalenhet();
      for (var saksmappeId : saksmappeIds) {
        delete("/saksmappe/" + saksmappeId);
      }
      if (lagretSoekId != null) {
        delete("/lagretSoek/" + lagretSoekId, accessToken);
      }
      deleteAdmin("/enhet/" + kommune.getId());
    }
  }
}
