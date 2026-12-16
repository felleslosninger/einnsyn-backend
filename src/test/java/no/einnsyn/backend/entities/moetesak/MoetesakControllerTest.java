package no.einnsyn.backend.entities.moetesak;

import static no.einnsyn.backend.testutils.Assertions.assertEqualInstants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.reflect.TypeToken;
import java.time.ZonedDateTime;
import java.util.List;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.dokumentbeskrivelse.models.DokumentbeskrivelseDTO;
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeDTO;
import no.einnsyn.backend.entities.moetesak.models.Moetesak;
import no.einnsyn.backend.entities.moetesak.models.MoetesakDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import no.einnsyn.backend.entities.utredning.models.UtredningDTO;
import no.einnsyn.backend.entities.vedtak.models.VedtakDTO;
import no.einnsyn.backend.utils.SlugGenerator;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class MoetesakControllerTest extends EinnsynControllerTestBase {

  ArkivDTO arkivDTO;
  ArkivdelDTO arkivdelDTO;
  MoetemappeDTO moetemappeDTO;

  @BeforeEach
  public void setUp() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    assertNotNull(arkivDTO.getId());

    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);

    response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", getMoetemappeJSON());
    moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);
    assertNotNull(moetemappeDTO.getId());
  }

  @AfterEach
  public void tearDown() throws Exception {
    var result = delete("/moetemappe/" + moetemappeDTO.getId());
    assertEquals(HttpStatus.OK, result.getStatusCode());

    result = delete("/arkiv/" + arkivDTO.getId());
    assertEquals(HttpStatus.OK, result.getStatusCode());
  }

  @Test
  void testMoetesakLifecycle() throws Exception {
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("offentligTittel", "unique offentlig tittel for slug");
    var result = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    var moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    var moetesakId = moetesakDTO.getId();
    var legacyReferanseTilMoetesak = moetesakDTO.getLegacyReferanseTilMoetesak();
    assertNotNull(moetesakId);

    // Verify that slug was generated
    var moetesakEntity = moetesakRepository.findById(moetesakId).orElse(null);
    assertNotNull(moetesakEntity);
    assertNotNull(moetesakEntity.getSlug(), "Slug should be generated for moetesak");
    var expectedSlug =
        SlugGenerator.generate(
            moetesakDTO.getMoetesaksaar()
                + "-"
                + moetesakDTO.getMoetesakssekvensnummer()
                + "-"
                + moetesakDTO.getOffentligTittel(),
            false);
    assertEquals(expectedSlug, moetesakEntity.getSlug(), "Slug should be correctly generated");
    assertNotNull(moetesakDTO.getSlug(), "Slug should be present in DTO");
    assertEquals(expectedSlug, moetesakDTO.getSlug(), "Slug in DTO should match expected slug");

    // Verify that we can get by id
    result = get("/moetesak/" + moetesakDTO.getId());
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    assertEquals(moetesakId, moetesakDTO.getId());
    assertEquals(legacyReferanseTilMoetesak, moetesakDTO.getLegacyReferanseTilMoetesak());

    // Verify that we can get by slug
    result = get("/moetesak/" + expectedSlug);
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);

    var moetesakUpdateJSON = getMoetesakJSON();
    var accessibleAfter = ZonedDateTime.now().plusDays(2);
    moetesakUpdateJSON.put("offentligTittel", "updatedOffentligTittel");
    moetesakUpdateJSON.put("accessibleAfter", accessibleAfter.toString());
    moetesakUpdateJSON.put("legacyReferanseTilMoetesak", "http://updatedReferanseTilMoetesak");
    result = patch("/moetesak/" + moetesakDTO.getId(), moetesakUpdateJSON);
    result = getAnon("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatusCode.valueOf(404), result.getStatusCode());

    result = getAdmin("/moetesak/" + moetesakDTO.getId());
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    assertEqualInstants(accessibleAfter.toString(), moetesakDTO.getAccessibleAfter());
    assertNotNull(moetesakDTO.getId());
    assertNotNull(moetesakDTO.getMoetemappe());
    assertEquals("http://updatedReferanseTilMoetesak", moetesakDTO.getLegacyReferanseTilMoetesak());
    assertEquals("updatedOffentligTittel", moetesakDTO.getOffentligTittel());
    assertEquals(
        moetesakJSON.get("offentligTittelSensitiv"), moetesakDTO.getOffentligTittelSensitiv());
    assertEquals(moetesakJSON.get("moetesakstype"), moetesakDTO.getMoetesakstype());
    assertEquals(moetesakJSON.get("moetesaksaar"), moetesakDTO.getMoetesaksaar());
    assertEquals(
        moetesakJSON.get("moetesakssekvensnummer"), moetesakDTO.getMoetesakssekvensnummer());
    assertEquals(moetemappeDTO.getUtvalg(), moetesakDTO.getUtvalg());
    assertEquals(moetesakJSON.get("videoLink"), moetesakDTO.getVideoLink());

    result = deleteAdmin("/moetesak/" + moetesakDTO.getId());
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    assertEquals(HttpStatus.OK, result.getStatusCode());
    assertEquals(Boolean.TRUE, moetesakDTO.getDeleted());

    result = get("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());
  }

  @Test
  void testJournalpostLinkedFromLegacyReferanseTilMoetesak() throws Exception {
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("externalId", "http://example.com/saksframlegg/existing");
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    var journalpostDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);

    // The journalpost exists before the moetesak
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("legacyReferanseTilMoetesak", "http://example.com/saksframlegg/existing");
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    var moetesakId = gson.fromJson(response.getBody(), MoetesakDTO.class).getId();
    assertEquals(journalpostDTO.getId(), getLinkedJournalpostId(moetesakId));

    // The journalpost lists its moetesaker, but only those visible to the caller
    var unpublishedJSON = getMoetesakJSON();
    unpublishedJSON.put("legacyReferanseTilMoetesak", "http://example.com/saksframlegg/existing");
    unpublishedJSON.put("accessibleAfter", ZonedDateTime.now().plusDays(2).toString());
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", unpublishedJSON);
    var unpublishedMoetesakId = gson.fromJson(response.getBody(), MoetesakDTO.class).getId();
    var unpublishedMoetemappeJSON = getMoetemappeJSON();
    unpublishedMoetemappeJSON.put("accessibleAfter", ZonedDateTime.now().plusDays(2).toString());
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", unpublishedMoetemappeJSON);
    var unpublishedMoetemappeId = gson.fromJson(response.getBody(), MoetemappeDTO.class).getId();
    var publishedJSON = getMoetesakJSON();
    publishedJSON.put("legacyReferanseTilMoetesak", "http://example.com/saksframlegg/existing");
    publishedJSON.put("accessibleAfter", ZonedDateTime.now().minusDays(1).toString());
    response = post("/moetemappe/" + unpublishedMoetemappeId + "/moetesak", publishedJSON);
    var inUnpublishedMoetemappeId = gson.fromJson(response.getBody(), MoetesakDTO.class).getId();
    assertEquals(
        List.of(moetesakId, unpublishedMoetesakId, inUnpublishedMoetemappeId),
        getMoetesakIds(get("/journalpost/" + journalpostDTO.getId())));
    assertEquals(
        List.of(moetesakId), getMoetesakIds(getAnon("/journalpost/" + journalpostDTO.getId())));
    assertEquals(HttpStatus.OK, delete("/moetesak/" + unpublishedMoetesakId).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/moetemappe/" + unpublishedMoetemappeId).getStatusCode());

    // A reference to a journalpost that doesn't exist (yet) replaces the link
    moetesakJSON.put("legacyReferanseTilMoetesak", "http://example.com/saksframlegg/later");
    response = patch("/moetesak/" + moetesakId, moetesakJSON);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNull(getLinkedJournalpostId(moetesakId));

    // The journalpost is added after the moetesaker that reference it
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    var otherMoetesakId = gson.fromJson(response.getBody(), MoetesakDTO.class).getId();
    journalpostJSON.put("externalId", "http://example.com/saksframlegg/later");
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    var laterJournalpostDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    assertEquals(List.of(moetesakId, otherMoetesakId), getMoetesakIds(response));
    assertEquals(laterJournalpostDTO.getId(), getLinkedJournalpostId(moetesakId));
    assertEquals(laterJournalpostDTO.getId(), getLinkedJournalpostId(otherMoetesakId));

    // Resending a reference that is stale after an IRI change keeps the link
    var renameJSON = new JSONObject();
    renameJSON.put("externalId", "http://example.com/saksframlegg/renamed");
    response = patch("/journalpost/" + laterJournalpostDTO.getId(), renameJSON);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = patch("/moetesak/" + moetesakId, moetesakJSON);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(laterJournalpostDTO.getId(), getLinkedJournalpostId(moetesakId));

    // The journalpost wins over the legacy reference, which is updated to match
    var linkJSON = new JSONObject();
    linkJSON.put("journalpost", journalpostDTO.getId());
    linkJSON.put("legacyReferanseTilMoetesak", "http://example.com/saksframlegg/later");
    response = patch("/moetesak/" + moetesakId, linkJSON);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(journalpostDTO.getId(), moetesakDTO.getJournalpost().getId());
    assertEquals(
        "http://example.com/saksframlegg/existing", moetesakDTO.getLegacyReferanseTilMoetesak());

    // Deleting a linked journalpost unlinks it
    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappeDTO.getId()).getStatusCode());
    assertNull(getLinkedJournalpostId(moetesakId));
  }

  private List<String> getMoetesakIds(ResponseEntity<String> journalpostResponse) {
    assertTrue(journalpostResponse.getStatusCode().is2xxSuccessful());
    var journalpost = gson.fromJson(journalpostResponse.getBody(), JournalpostDTO.class);
    return journalpost.getMoetesak().stream().map(ExpandableField::getId).toList();
  }

  private String getLinkedJournalpostId(String moetesakId) throws Exception {
    var response = get("/moetesak/" + moetesakId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var journalpost = gson.fromJson(response.getBody(), MoetesakDTO.class).getJournalpost();
    return journalpost != null ? journalpost.getId() : null;
  }

  @Test
  void testMoetesakTilBehandling() throws Exception {
    var moetesakJSON = getMoetesakJSON();
    var result = post("/moetesak", moetesakJSON);
    var moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    var moetesakId = moetesakDTO.getId();
    assertNotNull(moetesakId);
    assertEquals(moetesakJSON.get("utvalg"), moetesakDTO.getUtvalg());
    assertEquals(journalenhetId, moetesakDTO.getUtvalgObjekt().getId());

    // Add to moetemappe
    moetesakJSON.put("moetemappe", moetemappeDTO.getId());
    result = patch("/moetesak/" + moetesakDTO.getId(), moetesakJSON);
    assertEquals(HttpStatus.OK, result.getStatusCode());
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    assertEquals(moetemappeDTO.getId(), moetesakDTO.getMoetemappe().getId());
    assertEquals(moetemappeDTO.getUtvalg(), moetesakDTO.getUtvalg());
    assertEquals(moetemappeDTO.getUtvalgObjekt().getId(), moetesakDTO.getUtvalgObjekt().getId());

    // Delete
    result = delete("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatus.OK, result.getStatusCode());
  }

  /*
   * Test bug where double updates combined with enrich_legacy trigger reset externalId
   *
   * Steps to reproduce the bug:
   * - setExternalId("updated") -> entity dirty
   * - Native query -> auto-flush -> UPDATE: external_id=updated, iri=original
   * - Trigger sets iri=updated in DB
   * - More fields are updated in fromDTO -> entity is dirty again
   * - saveAndFlush() -> sends ALL fields including iri=original (stale)
   * - enrich_legacy trigger sees iri changed (original != updated in DB), external_id unchanged -> reverts
   */
  @Test
  void testUpdateExternalIdPersists() throws Exception {
    var moetemappeExternalId = "http://example.com/moetemappe/1";
    var originalExternalId = "http://example.com/moetesak/original";
    var updatedExternalId = "http://example.com/moetesak/updated";

    // Create a moetemappe with an externalId so we can reference it by IRI
    var moetemappeJSON = getMoetemappeJSON();
    moetemappeJSON.put("externalId", moetemappeExternalId);
    var moetemappeResponse =
        post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", moetemappeJSON);
    assertEquals(HttpStatus.CREATED, moetemappeResponse.getStatusCode());
    var testMoetemappeDTO = gson.fromJson(moetemappeResponse.getBody(), MoetemappeDTO.class);

    try {
      var createJSON = getMoetesakJSON();
      createJSON.put("externalId", originalExternalId);

      var createResponse =
          post("/moetemappe/" + testMoetemappeDTO.getId() + "/moetesak", createJSON);
      assertEquals(HttpStatus.CREATED, createResponse.getStatusCode());
      var createdDTO = gson.fromJson(createResponse.getBody(), MoetesakDTO.class);

      // Update externalId along with utvalg. The utvalg lookup uses a native query,
      // which causes Hibernate to flush all dirty entities (including the stale IRI).
      var updateJSON = new JSONObject();
      updateJSON.put("externalId", updatedExternalId);
      updateJSON.put("moetemappe", moetemappeExternalId);
      updateJSON.put("utvalg", "someUtvalg");

      var updateResponse = patch("/moetesak/" + createdDTO.getId(), updateJSON);
      assertEquals(HttpStatus.OK, updateResponse.getStatusCode());
      var updatedDTO = gson.fromJson(updateResponse.getBody(), MoetesakDTO.class);
      assertEquals(updatedExternalId, updatedDTO.getExternalId());

      var persisted = moetesakRepository.findByExternalId(updatedExternalId);
      assertNotNull(persisted);
      assertEquals(updatedExternalId, persisted.getExternalId());

      deleteAdmin("/moetesak/" + createdDTO.getId());
    } finally {
      deleteAdmin("/moetemappe/" + testMoetemappeDTO.getId());
    }
  }

  @Test
  void testOtherUsersCannotCreateMoetesakInForeignMoetemappe() throws Exception {
    var foreignMoetesakJSON = getMoetesakJSON();
    foreignMoetesakJSON.put("moetemappe", moetemappeDTO.getId());
    var response = post("/moetesak", foreignMoetesakJSON, journalenhet2Key);

    try {
      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    } catch (AssertionError e) {
      var unauthorizedMoetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
      deleteAdmin("/moetesak/" + unauthorizedMoetesakDTO.getId());
      throw e;
    }
  }

  @Test
  void testOtherUsersCannotAddDokumentbeskrivelseToForeignMoetesak() throws Exception {
    var moetesakJSON = getMoetesakJSON();
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    try {
      response =
          post(
              "/moetesak/" + moetesakDTO.getId() + "/dokumentbeskrivelse",
              getDokumentbeskrivelseJSON(),
              journalenhet2Key);
      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    } finally {
      deleteAdmin("/moetesak/" + moetesakDTO.getId());
    }
  }

  @Test
  void testOtherUsersCannotAddUtredningToForeignMoetesak() throws Exception {
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    try {
      response =
          post(
              "/moetesak/" + moetesakDTO.getId() + "/utredning",
              getUtredningJSON(),
              journalenhet2Key);
      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    } finally {
      deleteAdmin("/moetesak/" + moetesakDTO.getId());
    }
  }

  @Test
  void testOtherUsersCannotAddVedtakToForeignMoetesak() throws Exception {
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    try {
      response =
          post("/moetesak/" + moetesakDTO.getId() + "/vedtak", getVedtakJSON(), journalenhet2Key);
      assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    } finally {
      deleteAdmin("/moetesak/" + moetesakDTO.getId());
    }
  }

  @Test
  void testMoetesakWithChildren() throws Exception {
    var moetesakJSON = getMoetesakJSON();
    var result = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    var moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    var moetesakId = moetesakDTO.getId();
    assertNotNull(moetesakId);

    var utredningDTO = moetesakDTO.getUtredning().getExpandedObject();
    assertNotNull(utredningDTO.getId());
    assertEquals("Utredning", utredningDTO.getEntity());

    var utredningSaksbeskrivelseDTO = utredningDTO.getSaksbeskrivelse().getExpandedObject();
    assertNotNull(utredningSaksbeskrivelseDTO.getId());
    assertEquals("Moetesaksbeskrivelse", utredningSaksbeskrivelseDTO.getEntity());

    var utredningInnstilling = utredningDTO.getInnstilling().getExpandedObject();
    assertNotNull(utredningInnstilling.getId());
    assertEquals("Moetesaksbeskrivelse", utredningInnstilling.getEntity());

    var utredningsdokument = utredningDTO.getUtredningsdokument();
    assertEquals(2, utredningsdokument.size());
    for (var utredningsdokumentField : utredningsdokument) {
      var utredningsdokumentDTO = utredningsdokumentField.getExpandedObject();
      assertNotNull(utredningsdokumentDTO.getId());
      assertEquals("Dokumentbeskrivelse", utredningsdokumentDTO.getEntity());
    }

    var innstilling = moetesakDTO.getInnstilling().getExpandedObject();
    assertNotNull(innstilling.getId());
    assertEquals("Moetesaksbeskrivelse", innstilling.getEntity());

    var vedtakDTO = moetesakDTO.getVedtak().getExpandedObject();
    assertNotNull(vedtakDTO.getId());
    assertEquals("Vedtak", vedtakDTO.getEntity());

    result = get("/moetesak/" + moetesakDTO.getId());
    moetesakDTO = gson.fromJson(result.getBody(), MoetesakDTO.class);
    assertEquals(moetesakId, moetesakDTO.getId());

    result = delete("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatus.OK, result.getStatusCode());

    result = get("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    result = get("/utredning/" + utredningDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    result = get("/moetesaksbeskrivelse/" + utredningSaksbeskrivelseDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    result = get("/moetesaksbeskrivelse/" + utredningInnstilling.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    result = get("/moetesaksbeskrivelse/" + innstilling.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    result = get("/vedtak/" + vedtakDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());

    for (var utredningsdokumentField : utredningsdokument) {
      var utredningsdokumentDTO = utredningsdokumentField.getExpandedObject();
      result = get("/dokumentbeskrivelse/" + utredningsdokumentDTO.getId());
      assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());
    }
  }

  @Test
  void testDokumentbeskrivelse() throws Exception {
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    var moetesakId = moetesakDTO.getId();

    response =
        post("/moetesak/" + moetesakId + "/dokumentbeskrivelse", getDokumentbeskrivelseJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var dokumentbeskrivelse1DTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertNotNull(dokumentbeskrivelse1DTO.getId());

    response =
        post("/moetesak/" + moetesakId + "/dokumentbeskrivelse", getDokumentbeskrivelseJSON());
    var dokumentbeskrivelse2DTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertNotNull(dokumentbeskrivelse2DTO.getId());

    response =
        post("/moetesak/" + moetesakId + "/dokumentbeskrivelse", getDokumentbeskrivelseJSON());
    var dokumentbeskrivelse3DTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertNotNull(dokumentbeskrivelse3DTO.getId());

    // Add another unrelated one, to make sure we filter by moetesakId
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    var unrelatedMoetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    response =
        post(
            "/moetesak/" + unrelatedMoetesakDTO.getId() + "/dokumentbeskrivelse",
            getDokumentbeskrivelseJSON());
    var unrelatedDokumentbeskrivelseDTO =
        gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);

    // DESC
    var type = new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType();
    response = get("/moetesak/" + moetesakId + "/dokumentbeskrivelse");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<DokumentbeskrivelseDTO> dokumentbeskrivelseList =
        gson.fromJson(response.getBody(), type);
    assertEquals(3, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelseList.getItems().get(2).getId());
    assertEquals(
        dokumentbeskrivelse2DTO.getId(), dokumentbeskrivelseList.getItems().get(1).getId());
    assertEquals(
        dokumentbeskrivelse3DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // DESC startingAfter
    response =
        get(
            "/moetesak/"
                + moetesakId
                + "/dokumentbeskrivelse?startingAfter="
                + dokumentbeskrivelse2DTO.getId());
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), type);
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // DESC endingBefore
    response =
        get(
            "/moetesak/"
                + moetesakId
                + "/dokumentbeskrivelse?endingBefore="
                + dokumentbeskrivelse2DTO.getId());
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), type);
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse3DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // ASC
    response = get("/moetesak/" + moetesakId + "/dokumentbeskrivelse?sortOrder=asc");
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), type);
    assertEquals(3, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());
    assertEquals(
        dokumentbeskrivelse2DTO.getId(), dokumentbeskrivelseList.getItems().get(1).getId());
    assertEquals(
        dokumentbeskrivelse3DTO.getId(), dokumentbeskrivelseList.getItems().get(2).getId());

    // ASC startingAfter
    response =
        get(
            "/moetesak/"
                + moetesakId
                + "/dokumentbeskrivelse?startingAfter="
                + dokumentbeskrivelse2DTO.getId()
                + "&sortOrder=asc");
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), type);
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse3DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // ASC endingBefore
    response =
        get(
            "/moetesak/"
                + moetesakId
                + "/dokumentbeskrivelse?endingBefore="
                + dokumentbeskrivelse2DTO.getId()
                + "&sortOrder=asc");
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), type);
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    response = delete("/moetesak/" + moetesakId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, get("/moetesak/" + moetesakId).getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND,
        get("/dokumentbeskrivelse/" + dokumentbeskrivelse1DTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND,
        get("/dokumentbeskrivelse/" + dokumentbeskrivelse2DTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND,
        get("/dokumentbeskrivelse/" + dokumentbeskrivelse3DTO.getId()).getStatusCode());

    response = delete("/moetesak/" + unrelatedMoetesakDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND, get("/moetesak/" + unrelatedMoetesakDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND,
        get("/dokumentbeskrivelse/" + unrelatedDokumentbeskrivelseDTO.getId()).getStatusCode());
  }

  // Test orphan deletion
  @Test
  void testDokumentbeskrivelseDeletion() throws Exception {
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    var moetesak1DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Add a dokumentbeskrivelse
    response =
        post(
            "/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse",
            getDokumentbeskrivelseJSON());
    var dokumentbeskrivelseDTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);

    // Add another moetesak with the same dokumentbeskrivelse
    var moetesak2JSON = getMoetesakJSON();
    moetesak2JSON.put(
        "dokumentbeskrivelse", new JSONArray(List.of(dokumentbeskrivelseDTO.getId())));
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesak2JSON);
    var moetesak2DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Make sure both have the same dokumentbeskrivelse
    response = get("/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse");
    PaginatedList<DokumentbeskrivelseDTO> dokumentbeskrivelseList =
        gson.fromJson(
            response.getBody(),
            new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType());
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(dokumentbeskrivelseDTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    response = get("/moetesak/" + moetesak2DTO.getId() + "/dokumentbeskrivelse");
    dokumentbeskrivelseList =
        gson.fromJson(
            response.getBody(),
            new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType());
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(dokumentbeskrivelseDTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // Make sure we can get the dokumentbeskrivelse
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelseDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete the first moetesak
    response = delete("/moetesak/" + moetesak1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Make sure the moetesak is deleted
    response = get("/moetesak/" + moetesak1DTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    // Make sure the dokumentbeskrivelse is still there
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelseDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete the second moetesak
    response = delete("/moetesak/" + moetesak2DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Make sure the moetesak is deleted
    response = get("/moetesak/" + moetesak2DTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    // Make sure the dokumentbeskrivelse is deleted
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelseDTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
  }

  @Test
  void addExistingDokumentbeskrivelse() throws Exception {

    // Add moetesak1
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesak1DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Add moetesak2
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesak2DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Add dokumentbeskrivelse
    response =
        post(
            "/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse",
            getDokumentbeskrivelseJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var dokumentbeskrivelseDTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    var dokumentbeskrivelseId = dokumentbeskrivelseDTO.getId();

    // Add the same dokumentbeskrivelse to moetesak2
    response =
        post("/moetesak/" + moetesak2DTO.getId() + "/dokumentbeskrivelse", dokumentbeskrivelseId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    dokumentbeskrivelseDTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertEquals(dokumentbeskrivelseId, dokumentbeskrivelseDTO.getId());

    // Make sure the dokumentbeskrivelse is in both moetesak1 and moetesak2
    response = get("/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse");
    PaginatedList<DokumentbeskrivelseDTO> dokumentbeskrivelseList =
        gson.fromJson(
            response.getBody(),
            new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType());
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(dokumentbeskrivelseId, dokumentbeskrivelseList.getItems().getFirst().getId());

    response = get("/moetesak/" + moetesak2DTO.getId() + "/dokumentbeskrivelse");
    dokumentbeskrivelseList =
        gson.fromJson(
            response.getBody(),
            new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType());
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(dokumentbeskrivelseId, dokumentbeskrivelseList.getItems().getFirst().getId());

    // Delete moetesak1, the dokumentbeskrivelse should still be in moetesak2
    response = delete("/moetesak/" + moetesak1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = get("/moetesak/" + moetesak1DTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelseId);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Delete moetesak2, the dokumentbeskrivelse should be deleted
    response = delete("/moetesak/" + moetesak2DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = get("/moetesak/" + moetesak2DTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelseId);
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
  }

  @Test
  void checkLegacyArkivskaperFromJournalenhet() throws Exception {
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", getMoetemappeJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);

    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());

    var journalenhet = enhetRepository.findById(journalenhetId).orElse(null);
    var moetesak = moetesakRepository.findById(moetesakDTO.getId()).orElse(null);
    assertEquals(journalenhet.getIri(), moetesak.getArkivskaper());

    delete("/moetemappe/" + moetemappeDTO.getId());
    assertNull(moetesakRepository.findById(moetesakDTO.getId()).orElse(null));
  }

  @Test
  void checkLegacyArkivskaperFromAdmEnhet() throws Exception {
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", getMoetemappeJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);

    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("utvalg", "UNDER");
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());

    var journalenhet = enhetRepository.findById(underenhetId).orElse(null);
    var moetesak = moetesakRepository.findById(moetesakDTO.getId()).orElse(null);
    assertEquals(journalenhet.getIri(), moetesak.getArkivskaper());

    delete("/moetemappe/" + moetemappeDTO.getId());
    assertNull(moetesakRepository.findById(moetesakDTO.getId()).orElse(null));
  }

  @Test
  void testDeleteDokumentbeskrivelseFromMoetesak() throws Exception {
    var listType = new TypeToken<PaginatedList<DokumentbeskrivelseDTO>>() {}.getType();

    // Add two Moetesak
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesak1DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesak2DTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Add a dokumentbeskrivelse to the first moetesak
    response =
        post(
            "/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse",
            getDokumentbeskrivelseJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var dokumentbeskrivelse1DTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertNotNull(dokumentbeskrivelse1DTO.getId());

    // Add the same dokumentbeskrivelse to the second moetesak
    response =
        post(
            "/moetesak/" + moetesak2DTO.getId() + "/dokumentbeskrivelse",
            dokumentbeskrivelse1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var dokumentbeskrivelse2DTO = gson.fromJson(response.getBody(), DokumentbeskrivelseDTO.class);
    assertEquals(dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelse2DTO.getId());

    // Delete the dokumentbeskrivelse from the first moetesak
    response =
        delete(
            "/moetesak/"
                + moetesak1DTO.getId()
                + "/dokumentbeskrivelse/"
                + dokumentbeskrivelse1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Make sure the dokumentbeskrivelse still exists
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelse1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Make sure it is removed from the first moetesak
    response = get("/moetesak/" + moetesak1DTO.getId() + "/dokumentbeskrivelse");
    PaginatedList<DokumentbeskrivelseDTO> dokumentbeskrivelseList =
        gson.fromJson(response.getBody(), listType);
    assertEquals(0, dokumentbeskrivelseList.getItems().size());

    // Make sure it is still in the second moetesak
    response = get("/moetesak/" + moetesak2DTO.getId() + "/dokumentbeskrivelse");
    dokumentbeskrivelseList = gson.fromJson(response.getBody(), listType);
    assertEquals(1, dokumentbeskrivelseList.getItems().size());
    assertEquals(
        dokumentbeskrivelse1DTO.getId(), dokumentbeskrivelseList.getItems().get(0).getId());

    // Delete the second moetesak
    response = delete("/moetesak/" + moetesak2DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, get("/moetesak/" + moetesak2DTO.getId()).getStatusCode());

    // Make sure the dokumentbeskrivelse is deleted
    response = get("/dokumentbeskrivelse/" + dokumentbeskrivelse1DTO.getId());
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    // Clean up
    response = delete("/moetesak/" + moetesak1DTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @Test
  void testExpandUtvalgObjekt() throws Exception {
    // Test expand on moetesak with parent moetemappe (utvalgObjekt comes from moetemappe)
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    var moetesakId = moetesakDTO.getId();

    // Without expand, utvalgObjekt should only have an ID
    response = get("/moetesak/" + moetesakId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO.getUtvalgObjekt().getId());
    assertNull(moetesakDTO.getUtvalgObjekt().getExpandedObject());

    // With expand, utvalgObjekt should have the full EnhetDTO
    response = get("/moetesak/" + moetesakId + "?expand=utvalgObjekt");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO.getUtvalgObjekt().getId());
    assertNotNull(moetesakDTO.getUtvalgObjekt().getExpandedObject());

    delete("/moetesak/" + moetesakId);

    // Test expand on standalone moetesak without moetemappe (utvalgObjekt comes from moetesak)
    response = post("/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    moetesakId = moetesakDTO.getId();

    // Without expand
    response = get("/moetesak/" + moetesakId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO.getUtvalgObjekt().getId());
    assertNull(moetesakDTO.getUtvalgObjekt().getExpandedObject());

    // With expand
    response = get("/moetesak/" + moetesakId + "?expand=utvalgObjekt");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO.getUtvalgObjekt().getId());
    assertNotNull(moetesakDTO.getUtvalgObjekt().getExpandedObject());

    delete("/moetesak/" + moetesakId);
  }

  @Test
  void testMoetesakstype() throws Exception {
    // Test all moetesakstype mappings
    for (var testData : provideMoetesakstypeTestData()) {
      var expectedType = (MoetesakDTO.MoetesakstypeEnum) testData.get(0);
      var legacyType = (String) testData.get(1);

      testMoetesakstypeMapping(expectedType, legacyType);
    }
  }

  private void testMoetesakstypeMapping(
      MoetesakDTO.MoetesakstypeEnum expectedType, String legacyType) throws Exception {
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.remove("moetesakstype");
    moetesakJSON.remove("utredning");
    moetesakJSON.remove("vedtak");
    moetesakJSON.remove("innstilling");
    moetesakJSON.put("moetesakstype", "annet");
    moetesakJSON.put("legacyMoetesakstype", legacyType);
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(
        expectedType.toString(),
        moetesakDTO.getMoetesakstype(),
        "Expected moetesakstype " + expectedType.toString() + " for legacy type: " + legacyType);
    delete("/moetesak/" + moetesakDTO.getId());
  }

  private static List<List<Object>> provideMoetesakstypeTestData() {
    return List.of(
        // MOETE
        List.of(
            MoetesakDTO.MoetesakstypeEnum.MOETE,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/møtesakstype_annet"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.MOETE,
            "http://møtesakstype.976819853.no/7/Notater+og+orienteringer+fra+byr%c3%a5det%2c+henvendelser+til+utvalget"),
        List.of(MoetesakDTO.MoetesakstypeEnum.MOETE, "moetesakstypeannet"),
        List.of(MoetesakDTO.MoetesakstypeEnum.MOETE, "Notater og orienteringer"),

        // POLITISK
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/politiskSak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK,
            "http://møtesakstype.976819837.no/5/Byr%c3%a5dssak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK, "http://møtesakstype.976819837.no/5/Byrådssak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK,
            "http://møtesakstype.976819853.no/3/Politisk+sak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK,
            "http://møtesakstype.976819853.no/5/Faste+saker"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.POLITISK,
            "http://møtesakstype.958935420.no/4/Klagenemnda"),
        List.of(MoetesakDTO.MoetesakstypeEnum.POLITISK, "politisk sak"),
        List.of(MoetesakDTO.MoetesakstypeEnum.POLITISK, "politisksak"),
        List.of(MoetesakDTO.MoetesakstypeEnum.POLITISK, "Byrådssaker og faste saker"),

        // DELEGERT
        List.of(
            MoetesakDTO.MoetesakstypeEnum.DELEGERT,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/delegertSak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.DELEGERT,
            "http://møtesakstype.974778807.no/2/Administrativ+sak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.DELEGERT,
            "http://møtesakstype.976819853.no/7/Delegert+sak+med+vedtak"),
        List.of(MoetesakDTO.MoetesakstypeEnum.DELEGERT, "delegert sak"),
        List.of(MoetesakDTO.MoetesakstypeEnum.DELEGERT, "delegert"),

        // INTERPELLASJON
        List.of(
            MoetesakDTO.MoetesakstypeEnum.INTERPELLASJON,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/interpellasjon"),
        List.of(MoetesakDTO.MoetesakstypeEnum.INTERPELLASJON, "interpellasjon"),

        // GODKJENNING
        List.of(
            MoetesakDTO.MoetesakstypeEnum.GODKJENNING,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/godkjenning"),
        List.of(MoetesakDTO.MoetesakstypeEnum.GODKJENNING, "godkjenning"),

        // REFERAT
        List.of(
            MoetesakDTO.MoetesakstypeEnum.REFERAT,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/referat"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.REFERAT,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/referatsak"),
        List.of(
            MoetesakDTO.MoetesakstypeEnum.REFERAT,
            "http://møtesakstype.958935420.no/4/Referatsaker"),
        List.of(MoetesakDTO.MoetesakstypeEnum.REFERAT, "referat"),

        // ORIENTERING
        List.of(
            MoetesakDTO.MoetesakstypeEnum.ORIENTERING,
            "http://www.arkivverket.no/standarder/noark5/arkivstruktur/orienteringssak"),
        List.of(MoetesakDTO.MoetesakstypeEnum.ORIENTERING, "orientering"),

        // ANNET (default fallback)
        List.of(MoetesakDTO.MoetesakstypeEnum.ANNET, "unknown_type"),
        List.of(MoetesakDTO.MoetesakstypeEnum.ANNET, "ukjent"));
  }

  // Nested objects created through a parent PATCH are validated with the Insert group (converted
  // from Update in ExpandableField, since expanded objects are always new objects), so incomplete
  // nested objects must be rejected
  // instead of replacing existing sub-objects with empty ones.
  @Test
  void rejectIncompleteNestedObjectsOnPatch() throws Exception {
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", getMoetesakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    var utredningId = moetesakDTO.getUtredning().getId();

    // Empty nested utredning
    var patchJSON = new JSONObject().put("utredning", new JSONObject());
    response = patch("/moetesak/" + moetesakDTO.getId(), patchJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // Empty nested vedtak
    patchJSON = new JSONObject().put("vedtak", new JSONObject());
    response = patch("/moetesak/" + moetesakDTO.getId(), patchJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // Empty nested innstilling
    patchJSON = new JSONObject().put("innstilling", new JSONObject());
    response = patch("/moetesak/" + moetesakDTO.getId(), patchJSON);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // The existing utredning must not have been replaced by the rejected PATCHes
    response = get("/moetesak/" + moetesakDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var refreshedDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(utredningId, refreshedDTO.getUtredning().getId());
  }

  @Test
  void testUtredningAndVedtakSubResources() throws Exception {
    // Create a Moetesak without utredning and vedtak
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.remove("utredning");
    moetesakJSON.remove("vedtak");
    var response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);

    // Get utredning and vedtak before they exist
    response = get("/moetesak/" + moetesakDTO.getId() + "/utredning");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNull(gson.fromJson(response.getBody(), UtredningDTO.class));

    response = get("/moetesak/" + moetesakDTO.getId() + "/vedtak");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNull(gson.fromJson(response.getBody(), VedtakDTO.class));

    // Add utredning
    response = post("/moetesak/" + moetesakDTO.getId() + "/utredning", getUtredningJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var utredningDTO = gson.fromJson(response.getBody(), UtredningDTO.class);
    assertNotNull(utredningDTO.getId());

    // Add vedtak
    response = post("/moetesak/" + moetesakDTO.getId() + "/vedtak", getVedtakJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var vedtakDTO = gson.fromJson(response.getBody(), VedtakDTO.class);
    assertNotNull(vedtakDTO.getId());

    // Get utredning and vedtak
    response = get("/moetesak/" + moetesakDTO.getId() + "/utredning");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        utredningDTO.getId(), gson.fromJson(response.getBody(), UtredningDTO.class).getId());

    response = get("/moetesak/" + moetesakDTO.getId() + "/vedtak");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(vedtakDTO.getId(), gson.fromJson(response.getBody(), VedtakDTO.class).getId());
  }

  /** The slug base includes moetesaksaar and moetesakssekvensnummer when they are set. */
  @Test
  void testGetSlugBase() {
    var moetesak = new Moetesak();
    moetesak.setOffentligTittel("tittel");
    assertEquals("tittel", moetesakService.getSlugBase(moetesak));

    moetesak.setMoetesaksaar(2020);
    assertEquals("2020-tittel", moetesakService.getSlugBase(moetesak));

    moetesak.setMoetesakssekvensnummer(42);
    assertEquals("2020-42-tittel", moetesakService.getSlugBase(moetesak));
  }

  @Test
  void useFallbackIriIfExternalIdIsNotAnIri() throws Exception {

    var moetemappeResponse =
        post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", getMoetemappeJSON());
    assertEquals(HttpStatus.CREATED, moetemappeResponse.getStatusCode());
    var moetemappe1DTO = gson.fromJson(moetemappeResponse.getBody(), MoetemappeDTO.class);
    assertNotNull(moetemappe1DTO);

    var moetesakJSON = getMoetesakJSON();
    var externalId = "this-is-not-an-iri";
    moetesakJSON.put("externalId", externalId);
    var moetesakResponse =
        post("/moetemappe/" + moetemappe1DTO.getId() + "/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, moetesakResponse.getStatusCode());
    var moetesakDTO = gson.fromJson(moetesakResponse.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO);

    assertEquals(externalId, moetesakDTO.getExternalId());
    var moetesak = moetesakRepository.findById(moetesakDTO.getId()).orElseThrow();
    assertEquals("http://" + moetesak.getId(), moetesak.getLegacyIri());

    delete("/moetemappe/" + moetemappe1DTO.getId());
  }
}
