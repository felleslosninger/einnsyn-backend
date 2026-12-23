package no.einnsyn.backend.entities.enhet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.reflect.TypeToken;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.apikey.models.ApiKeyDTO;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import no.einnsyn.backend.entities.innsynskrav.models.InnsynskravDTO;
import no.einnsyn.backend.entities.innsynskravbestilling.InnsynskravBestillingTestService;
import no.einnsyn.backend.entities.innsynskravbestilling.models.InnsynskravBestillingDTO;
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeDTO;
import no.einnsyn.backend.entities.moetesak.models.MoetesakDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import no.einnsyn.backend.utils.SlugGenerator;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class EnhetControllerTest extends EinnsynControllerTestBase {

  @Lazy @Autowired private InnsynskravBestillingTestService innsynskravTestService;

  @Test
  void hiddenEnhetStaysVisibleButItsContentIsHidden() throws Exception {
    var enhetListType = new TypeToken<PaginatedList<EnhetDTO>>() {}.getType();
    var arkivListType = new TypeToken<PaginatedList<ArkivDTO>>() {}.getType();

    // Content owned by the Enhet that will be hidden, and by one of its descendants
    var response = post("/arkiv", getArkivJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkivId = gson.fromJson(response.getBody(), ArkivDTO.class).getId();
    response = post("/enhet/" + underenhetId + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var underenhetKey = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    response = post("/arkiv", getArkivJSON(), underenhetKey.getSecretKey());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var underenhetArkivId = gson.fromJson(response.getBody(), ArkivDTO.class).getId();

    var journalenhet = enhetRepository.findById(journalenhetId).orElseThrow();
    journalenhet.setSkjult(true);
    enhetRepository.saveAndFlush(journalenhet);
    try {
      // The Enhet and its descendants are still there for everyone
      assertEquals(HttpStatus.OK, getAnon("/enhet/" + journalenhetId).getStatusCode());
      assertEquals(HttpStatus.OK, getAnon("/enhet/" + underenhetId).getStatusCode());
      response = getAnon("/enhet?limit=100");
      assertEquals(HttpStatus.OK, response.getStatusCode());
      PaginatedList<EnhetDTO> enhetList = gson.fromJson(response.getBody(), enhetListType);
      assertTrue(enhetList.getItems().stream().anyMatch(e -> e.getId().equals(journalenhetId)));

      // Their content is not
      assertEquals(HttpStatus.NOT_FOUND, getAnon("/arkiv/" + arkivId).getStatusCode());
      assertEquals(HttpStatus.NOT_FOUND, getAnon("/arkiv/" + underenhetArkivId).getStatusCode());
      assertEquals(
          HttpStatus.NOT_FOUND, get("/arkiv/" + arkivId, journalenhet2Key).getStatusCode());
      response = getAnon("/enhet/" + journalenhetId + "/arkiv");
      assertEquals(HttpStatus.OK, response.getStatusCode());
      PaginatedList<ArkivDTO> arkivList = gson.fromJson(response.getBody(), arkivListType);
      assertTrue(arkivList.getItems().isEmpty());

      // Except to the hidden subtree itself and to admins
      assertEquals(HttpStatus.OK, get("/arkiv/" + arkivId).getStatusCode());
      assertEquals(HttpStatus.OK, get("/arkiv/" + underenhetArkivId).getStatusCode());
      assertEquals(
          HttpStatus.OK,
          get("/arkiv/" + underenhetArkivId, underenhetKey.getSecretKey()).getStatusCode());
      assertEquals(HttpStatus.OK, getAdmin("/arkiv/" + arkivId).getStatusCode());
      response = get("/enhet/" + journalenhetId + "/arkiv");
      assertEquals(HttpStatus.OK, response.getStatusCode());
      arkivList = gson.fromJson(response.getBody(), arkivListType);
      assertTrue(arkivList.getItems().stream().anyMatch(a -> a.getId().equals(arkivId)));
    } finally {
      journalenhet = enhetRepository.findById(journalenhetId).orElseThrow();
      journalenhet.setSkjult(false);
      enhetRepository.saveAndFlush(journalenhet);
      assertEquals(HttpStatus.OK, delete("/arkiv/" + arkivId).getStatusCode());
      assertEquals(HttpStatus.OK, delete("/arkiv/" + underenhetArkivId).getStatusCode());
      assertEquals(HttpStatus.OK, delete("/apiKey/" + underenhetKey.getId()).getStatusCode());
    }
  }

  @Test
  void insertEnhet() throws Exception {
    var enhetJSON = getEnhetJSON();
    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    assertEquals(enhetJSON.get("navn"), insertedEnhetDTO.getNavn());
    assertEquals(enhetJSON.get("navnNynorsk"), insertedEnhetDTO.getNavnNynorsk());
    assertEquals(enhetJSON.get("navnEngelsk"), insertedEnhetDTO.getNavnEngelsk());
    assertEquals(enhetJSON.get("navnSami"), insertedEnhetDTO.getNavnSami());
    assertEquals(enhetJSON.get("avsluttetDato").toString(), insertedEnhetDTO.getAvsluttetDato());
    assertEquals(enhetJSON.get("innsynskravEpost"), insertedEnhetDTO.getInnsynskravEpost());
    assertEquals(enhetJSON.get("kontaktpunktAdresse"), insertedEnhetDTO.getKontaktpunktAdresse());
    assertEquals(enhetJSON.get("kontaktpunktEpost"), insertedEnhetDTO.getKontaktpunktEpost());
    assertEquals(enhetJSON.get("kontaktpunktTelefon"), insertedEnhetDTO.getKontaktpunktTelefon());
    assertEquals(enhetJSON.get("orgnummer"), insertedEnhetDTO.getOrgnummer());
    assertEquals(enhetJSON.get("enhetskode"), insertedEnhetDTO.getEnhetskode());
    assertEquals(enhetJSON.get("enhetstype").toString(), insertedEnhetDTO.getEnhetstype());
    assertEquals(enhetJSON.get("skjult"), insertedEnhetDTO.getSkjult());
    assertEquals(enhetJSON.get("avsluttetDato").toString(), insertedEnhetDTO.getAvsluttetDato());
    String enhetId = insertedEnhetDTO.getId();

    // Verify that slug was generated
    var enhet = enhetRepository.findById(enhetId).orElse(null);
    assertNotNull(enhet);
    var expectedSlug = SlugGenerator.generate("Journalenhet" + "-" + enhet.getNavn(), false);
    assertEquals(expectedSlug, enhet.getSlug(), "Slug should be generated correctly");
    assertNotNull(insertedEnhetDTO.getSlug(), "Slug should be present in DTO");
    assertEquals(
        expectedSlug, insertedEnhetDTO.getSlug(), "Slug in DTO should match expected slug");

    // Check that we can get the new enhet from the API
    enhetResponse = get("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());

    // Check that we can get the new enhet by slug
    enhetResponse = get("/enhet/" + expectedSlug);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());

    // Check that we can update the enhet
    enhetJSON.put("navn", "updatedNavn");
    enhetResponse = patch("/enhet/" + enhetId, enhetJSON);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());
    insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    assertEquals(enhetJSON.get("navn"), insertedEnhetDTO.getNavn());

    // Check that we can delete the enhet
    enhetResponse = delete("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());

    // Check that the enhet is deleted
    enhetResponse = get("/enhet/" + enhetId);
    assertEquals(HttpStatus.NOT_FOUND, enhetResponse.getStatusCode());
  }

  @Test
  void insertEnhetPrefixesFallbackIri() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("externalId", "legacy-enhet-id");
    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var insertedEnhet = enhetRepository.findById(insertedEnhetDTO.getId()).orElseThrow();
    assertEquals("http://legacy-enhet-id", insertedEnhet.getIri());

    enhetJSON = getEnhetJSON(); // Gets new, unique orgnummer
    enhetJSON.put("externalId", "http://legacy-enhet-id-2");
    enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedPrefixedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var insertedPrefixedEnhet =
        enhetRepository.findById(insertedPrefixedEnhetDTO.getId()).orElseThrow();
    assertEquals("http://legacy-enhet-id-2", insertedPrefixedEnhet.getIri());

    enhetJSON = getEnhetJSON(); // Gets new, unique orgnummer
    assertEquals(false, enhetJSON.has("externalId"));
    enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedGeneratedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var insertedGeneratedEnhet =
        enhetRepository.findById(insertedGeneratedEnhetDTO.getId()).orElseThrow();
    assertEquals("http://" + insertedGeneratedEnhetDTO.getId(), insertedGeneratedEnhet.getIri());

    // An externalId that can't form a valid IRI falls back to the id
    enhetJSON = getEnhetJSON(); // Gets new, unique orgnummer
    enhetJSON.put("externalId", journalenhetId + "/administrativEnhet/Tekniske tjenester");
    enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedInvalidEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var insertedInvalidEnhet =
        enhetRepository.findById(insertedInvalidEnhetDTO.getId()).orElseThrow();
    assertEquals("http://" + insertedInvalidEnhetDTO.getId(), insertedInvalidEnhet.getIri());

    // An invalid externalId with a scheme isn't prefixed into "http://http://..."
    enhetJSON = getEnhetJSON(); // Gets new, unique orgnummer
    enhetJSON.put("externalId", "http://example.com:2147483648/enhet");
    enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedSchemeEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var insertedSchemeEnhet =
        enhetRepository.findById(insertedSchemeEnhetDTO.getId()).orElseThrow();
    assertEquals("http://" + insertedSchemeEnhetDTO.getId(), insertedSchemeEnhet.getIri());

    assertEquals(HttpStatus.OK, delete("/enhet/" + insertedEnhetDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK, delete("/enhet/" + insertedPrefixedEnhetDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK, delete("/enhet/" + insertedGeneratedEnhetDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK, delete("/enhet/" + insertedInvalidEnhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + insertedSchemeEnhetDTO.getId()).getStatusCode());
  }

  /**
   * Add new enhet with "parent" field
   *
   * @throws Exception
   */
  @Test
  void addUnderenhetWithParent() throws Exception {
    var parentEnhetDTO = getEnhetJSON();
    var parentEnhetResponse = post("/enhet/" + journalenhetId + "/underenhet", parentEnhetDTO);
    assertEquals(HttpStatus.CREATED, parentEnhetResponse.getStatusCode());
    var insertedParentEnhetDTO = gson.fromJson(parentEnhetResponse.getBody(), EnhetDTO.class);
    var parentEnhetId = insertedParentEnhetDTO.getId();

    var childEnhetDTO = getEnhetJSON();
    var childEnhetResponse = post("/enhet/" + parentEnhetId + "/underenhet", childEnhetDTO);
    assertEquals(HttpStatus.CREATED, childEnhetResponse.getStatusCode());
    var insertedChildEnhetDTO = gson.fromJson(childEnhetResponse.getBody(), EnhetDTO.class);
    var childEnhetId = insertedChildEnhetDTO.getId();

    // Check that the childEnhet has the parentEnhet as parent
    childEnhetResponse = get("/enhet/" + childEnhetId);
    assertEquals(HttpStatus.OK, childEnhetResponse.getStatusCode());
    insertedChildEnhetDTO = gson.fromJson(childEnhetResponse.getBody(), EnhetDTO.class);
    assertEquals(parentEnhetId, insertedChildEnhetDTO.getParent().getId());

    // Check that the parent has one underenhet
    parentEnhetResponse = get("/enhet/" + parentEnhetId);
    assertEquals(HttpStatus.OK, parentEnhetResponse.getStatusCode());
    insertedParentEnhetDTO = gson.fromJson(parentEnhetResponse.getBody(), EnhetDTO.class);
    assertEquals(1, insertedParentEnhetDTO.getUnderenhet().size());

    // Delete the parent
    parentEnhetResponse = delete("/enhet/" + parentEnhetId);
    assertEquals(HttpStatus.OK, parentEnhetResponse.getStatusCode());

    // Check that the parent is deleted
    parentEnhetResponse = get("/enhet/" + parentEnhetId);
    assertEquals(HttpStatus.NOT_FOUND, parentEnhetResponse.getStatusCode());

    // Check that the childEnhet is deleted
    childEnhetResponse = get("/enhet/" + childEnhetId);
    assertEquals(HttpStatus.NOT_FOUND, childEnhetResponse.getStatusCode());
  }

  @Test
  void testCannotSetEnhetAsOwnParent() throws Exception {
    var response = post("/enhet/" + journalenhetId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    var patchBody = new JSONObject();
    patchBody.put("parent", enhetDTO.getId());
    response = patch("/enhet/" + enhetDTO.getId(), patchBody);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    var errorResponse = gson.fromJson(response.getBody(), BadRequestException.ClientResponse.class);
    assertEquals(
        "Enhet cannot be reparented to itself or its own descendant", errorResponse.getMessage());

    response = get("/enhet/" + enhetDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(journalenhetId, enhetDTO.getParent().getId());

    assertEquals(HttpStatus.OK, delete("/enhet/" + enhetDTO.getId()).getStatusCode());
  }

  @Test
  void testCannotReparentEnhetToOwnDescendant() throws Exception {
    var response = post("/enhet/" + journalenhetId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var parentEnhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    response = post("/enhet/" + parentEnhetDTO.getId() + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var childEnhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    response = post("/enhet/" + childEnhetDTO.getId() + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var grandchildEnhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    var patchBody = new JSONObject();
    patchBody.put("parent", grandchildEnhetDTO.getId());
    response = patch("/enhet/" + parentEnhetDTO.getId(), patchBody);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    var errorResponse = gson.fromJson(response.getBody(), BadRequestException.ClientResponse.class);
    assertEquals(
        "Enhet cannot be reparented to itself or its own descendant", errorResponse.getMessage());

    response = get("/enhet/" + parentEnhetDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    parentEnhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(journalenhetId, parentEnhetDTO.getParent().getId());

    assertEquals(HttpStatus.OK, delete("/enhet/" + parentEnhetDTO.getId()).getStatusCode());
  }

  // Add and list underenheter using /underenhet endpoint
  @Test
  void addUnderenheter() throws Exception {
    var resultListType = new TypeToken<PaginatedList<EnhetDTO>>() {}.getType();
    var parentEnhetResponse = post("/enhet/" + journalenhetId + "/underenhet", getEnhetJSON());
    var parentEnhetDTO = gson.fromJson(parentEnhetResponse.getBody(), EnhetDTO.class);
    var parentId = parentEnhetDTO.getId();

    var child1EnhetResponse = post("/enhet/" + parentId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, child1EnhetResponse.getStatusCode());
    var child1EnhetDTO = gson.fromJson(child1EnhetResponse.getBody(), EnhetDTO.class);
    var child2EnhetResponse = post("/enhet/" + parentId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, child2EnhetResponse.getStatusCode());
    var child2EnhetDTO = gson.fromJson(child2EnhetResponse.getBody(), EnhetDTO.class);
    var child3EnhetResponse = post("/enhet/" + parentId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, child3EnhetResponse.getStatusCode());
    var child3EnhetDTO = gson.fromJson(child3EnhetResponse.getBody(), EnhetDTO.class);
    var child4EnhetResponse = post("/enhet/" + parentId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, child4EnhetResponse.getStatusCode());
    var child4EnhetDTO = gson.fromJson(child4EnhetResponse.getBody(), EnhetDTO.class);

    // List underenheter
    var underenheterResponse = get("/enhet/" + parentId + "/underenhet");
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    PaginatedList<EnhetDTO> underenheterDTO =
        gson.fromJson(underenheterResponse.getBody(), resultListType);
    var items = underenheterDTO.getItems();
    assertEquals(4, items.size());
    assertEquals(child4EnhetDTO.getId(), items.get(0).getId());
    assertEquals(child3EnhetDTO.getId(), items.get(1).getId());
    assertEquals(child2EnhetDTO.getId(), items.get(2).getId());
    assertEquals(child1EnhetDTO.getId(), items.get(3).getId());

    // Get ascending list
    underenheterResponse = get("/enhet/" + parentId + "/underenhet?sortOrder=asc");
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(4, underenheterDTO.getItems().size());
    assertEquals(child1EnhetDTO.getId(), items.get(0).getId());
    assertEquals(child2EnhetDTO.getId(), items.get(1).getId());
    assertEquals(child3EnhetDTO.getId(), items.get(2).getId());
    assertEquals(child4EnhetDTO.getId(), items.get(3).getId());

    // Get ascending list, startingAfter
    underenheterResponse =
        get(
            "/enhet/"
                + parentId
                + "/underenhet?sortOrder=asc&startingAfter="
                + child2EnhetDTO.getId());
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(2, underenheterDTO.getItems().size());
    assertEquals(child3EnhetDTO.getId(), items.get(0).getId());
    assertEquals(child4EnhetDTO.getId(), items.get(1).getId());

    // Get ascending list, endingBefore
    underenheterResponse =
        get(
            "/enhet/"
                + parentId
                + "/underenhet?sortOrder=asc&endingBefore="
                + child2EnhetDTO.getId());
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(1, underenheterDTO.getItems().size());
    assertEquals(child1EnhetDTO.getId(), items.get(0).getId());

    // Get descending list, startingAfter
    underenheterResponse =
        get(
            "/enhet/"
                + parentId
                + "/underenhet?sortOrder=desc&startingAfter="
                + child2EnhetDTO.getId());
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(1, underenheterDTO.getItems().size());
    assertEquals(child1EnhetDTO.getId(), items.get(0).getId());

    // Get descending list, endingBefore
    underenheterResponse =
        get(
            "/enhet/"
                + parentId
                + "/underenhet?sortOrder=desc&endingBefore="
                + child2EnhetDTO.getId());
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(2, underenheterDTO.getItems().size());
    assertEquals(child4EnhetDTO.getId(), items.get(0).getId());
    assertEquals(child3EnhetDTO.getId(), items.get(1).getId());

    // Get descending list, endingBefore
    underenheterResponse =
        get(
            "/enhet/"
                + parentId
                + "/underenhet?sortOrder=desc&endingBefore="
                + child1EnhetDTO.getId());
    assertEquals(HttpStatus.OK, underenheterResponse.getStatusCode());
    underenheterDTO = gson.fromJson(underenheterResponse.getBody(), resultListType);
    items = underenheterDTO.getItems();
    assertEquals(3, underenheterDTO.getItems().size());
    assertEquals(child4EnhetDTO.getId(), items.get(0).getId());
    assertEquals(child3EnhetDTO.getId(), items.get(1).getId());
    assertEquals(child2EnhetDTO.getId(), items.get(2).getId());

    // Delete
    assertEquals(HttpStatus.OK, delete("/enhet/" + parentEnhetDTO.getId()).getStatusCode());
  }

  // Test /enhet/{enhetId}/apiKey
  @Test
  @SuppressWarnings("java:S5961") // Allow 27 asserts
  void testEnhetApiKey() throws Exception {
    var enhetJSON = getEnhetJSON();
    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    var enhetId = insertedEnhetDTO.getId();

    // Add three API keys
    var response = post("/enhet/" + enhetId + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var apiKey1 = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    response = post("/enhet/" + enhetId + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var apiKey2 = gson.fromJson(response.getBody(), ApiKeyDTO.class);
    response = post("/enhet/" + enhetId + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var apiKey3 = gson.fromJson(response.getBody(), ApiKeyDTO.class);

    // List API keys (DESC)
    var type = new TypeToken<PaginatedList<ApiKeyDTO>>() {}.getType();
    response = get("/enhet/" + enhetId + "/apiKey");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<ApiKeyDTO> apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(3, apiKeyList.getItems().size());
    assertEquals(apiKey1.getId(), apiKeyList.getItems().get(2).getId());
    assertEquals(apiKey2.getId(), apiKeyList.getItems().get(1).getId());
    assertEquals(apiKey3.getId(), apiKeyList.getItems().get(0).getId());

    // List API keys (DESC) startingAfter
    response = get("/enhet/" + enhetId + "/apiKey?startingAfter=" + apiKey2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(1, apiKeyList.getItems().size());
    assertEquals(apiKey1.getId(), apiKeyList.getItems().get(0).getId());

    // List API keys (DESC) endingBefore
    response = get("/enhet/" + enhetId + "/apiKey?endingBefore=" + apiKey2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(1, apiKeyList.getItems().size());
    assertEquals(apiKey3.getId(), apiKeyList.getItems().get(0).getId());

    // List API keys (ASC)
    response = get("/enhet/" + enhetId + "/apiKey?sortOrder=asc");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(3, apiKeyList.getItems().size());
    assertEquals(apiKey1.getId(), apiKeyList.getItems().get(0).getId());
    assertEquals(apiKey2.getId(), apiKeyList.getItems().get(1).getId());
    assertEquals(apiKey3.getId(), apiKeyList.getItems().get(2).getId());

    // List API keys (ASC) startingAfter
    response = get("/enhet/" + enhetId + "/apiKey?sortOrder=asc&startingAfter=" + apiKey2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(1, apiKeyList.getItems().size());
    assertEquals(apiKey3.getId(), apiKeyList.getItems().get(0).getId());

    // List API keys (ASC) endingBefore
    response = get("/enhet/" + enhetId + "/apiKey?sortOrder=asc&endingBefore=" + apiKey2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    apiKeyList = gson.fromJson(response.getBody(), type);
    assertEquals(1, apiKeyList.getItems().size());
    assertEquals(apiKey1.getId(), apiKeyList.getItems().get(0).getId());

    // Delete the enhet
    enhetResponse = delete("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());
  }

  // Test /enhet/{enhetId}/innsynskrav
  @Test
  void testEnhetInnsynskrav() throws Exception {
    // Add saksmappe with journalposts
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    var saksmappeJSON = getSaksmappeJSON();
    // Innsynskrav for journalpost3 are sent to an underenhet
    var journalpost3JSON = getJournalpostJSON();
    journalpost3JSON.put("administrativEnhet", "UNDER");
    saksmappeJSON.put(
        "journalpost",
        new JSONArray(List.of(getJournalpostJSON(), getJournalpostJSON(), journalpost3JSON)));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappe = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    var journalpostList = new ArrayList<>(getJournalpostList(saksmappe.getId()).getItems());
    var journalpost3 =
        journalpostList.stream()
            .filter(jp -> "UNDER".equals(jp.getAdministrativEnhet()))
            .findFirst()
            .orElseThrow();
    journalpostList.remove(journalpost3);
    var journalpost1 = journalpostList.get(0);
    var journalpost2 = journalpostList.get(1);

    // Add journalpost for another enhet
    var journalpost4JSON = getJournalpostJSON();
    journalpost4JSON.put("journalenhet", journalenhet2Id);
    journalpost4JSON.put("administrativEnhetObjekt", journalenhet2Id);
    response = postAdmin("/saksmappe/" + saksmappe.getId() + "/journalpost", journalpost4JSON);
    var journalpost4 = gson.fromJson(response.getBody(), JournalpostDTO.class);

    // Add four InnsynskravBestilling
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    var innsynskrav = getInnsynskravJSON();
    innsynskravBestillingJSON.put("innsynskrav", new JSONArray(List.of(innsynskrav)));
    innsynskrav.put("journalpost", journalpost1.getId());
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestilling1DTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskrav1 = innsynskravBestilling1DTO.getInnsynskrav().getFirst();
    innsynskrav.put("journalpost", journalpost2.getId());
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestilling2DTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskrav2 = innsynskravBestilling2DTO.getInnsynskrav().getFirst();
    innsynskrav.put("journalpost", journalpost3.getId());
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestilling3DTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskrav3 = innsynskravBestilling3DTO.getInnsynskrav().getFirst();
    innsynskrav.put("journalpost", journalpost4.getId());
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestilling4DTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskrav4 = innsynskravBestilling4DTO.getInnsynskrav().getFirst();

    var type = new TypeToken<PaginatedList<InnsynskravDTO>>() {}.getType();

    // Unconfirmed orders are hidden from the Enhet
    response = get("/enhet/" + journalenhetId + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<InnsynskravDTO> innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(0, innsynskravList.getItems().size());
    response = get("/innsynskrav/" + innsynskrav1.getId());
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    for (var bestilling :
        List.of(
            innsynskravBestilling1DTO,
            innsynskravBestilling2DTO,
            innsynskravBestilling3DTO,
            innsynskravBestilling4DTO)) {
      verifyInnsynskravBestilling(bestilling);
    }
    response = get("/innsynskrav/" + innsynskrav1.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Check that journalenhet2 has one InnsynskravBestilling
    response = get("/enhet/" + journalenhet2Id + "/innsynskrav", journalenhet2Key);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav4.getId(), innsynskravList.getItems().get(0).getId());

    // The underenhet only sees what was sent to it
    response = get("/enhet/" + underenhetId + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav3.getId(), innsynskravList.getItems().get(0).getId());

    // List innsynskrav (DESC), including the underenhet's
    response = get("/enhet/" + journalenhetId + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(3, innsynskravList.getItems().size());
    assertEquals(innsynskrav1.getId(), innsynskravList.getItems().get(2).getId());
    assertEquals(innsynskrav2.getId(), innsynskravList.getItems().get(1).getId());
    assertEquals(innsynskrav3.getId(), innsynskravList.getItems().get(0).getId());

    // List innsynskrav (DESC) startingAfter
    response =
        get("/enhet/" + journalenhetId + "/innsynskrav?startingAfter=" + innsynskrav2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav1.getId(), innsynskravList.getItems().get(0).getId());

    // List innsynskrav (DESC) endingBefore
    response =
        get("/enhet/" + journalenhetId + "/innsynskrav?endingBefore=" + innsynskrav2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav3.getId(), innsynskravList.getItems().get(0).getId());

    // List innsynskrav (ASC)
    response = get("/enhet/" + journalenhetId + "/innsynskrav?sortOrder=asc");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(3, innsynskravList.getItems().size());
    assertEquals(innsynskrav1.getId(), innsynskravList.getItems().get(0).getId());
    assertEquals(innsynskrav2.getId(), innsynskravList.getItems().get(1).getId());
    assertEquals(innsynskrav3.getId(), innsynskravList.getItems().get(2).getId());

    // List innsynskrav (ASC) startingAfter
    response =
        get(
            "/enhet/"
                + journalenhetId
                + "/innsynskrav?sortOrder=asc&startingAfter="
                + innsynskrav2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav3.getId(), innsynskravList.getItems().get(0).getId());

    // List innsynskrav (ASC) endingBefore
    response =
        get(
            "/enhet/"
                + journalenhetId
                + "/innsynskrav?sortOrder=asc&endingBefore="
                + innsynskrav2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravList = gson.fromJson(response.getBody(), type);
    assertEquals(1, innsynskravList.getItems().size());
    assertEquals(innsynskrav1.getId(), innsynskravList.getItems().get(0).getId());

    // Clean up
    assertEquals(HttpStatus.OK, deleteAdmin("/arkiv/" + arkivDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        deleteAdmin("/innsynskravBestilling/" + innsynskravBestilling1DTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        deleteAdmin("/innsynskravBestilling/" + innsynskravBestilling2DTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        deleteAdmin("/innsynskravBestilling/" + innsynskravBestilling3DTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        deleteAdmin("/innsynskravBestilling/" + innsynskravBestilling4DTO.getId()).getStatusCode());

    deleteInnsynskravFromBestilling(innsynskravBestilling1DTO);
    deleteInnsynskravFromBestilling(innsynskravBestilling2DTO);
    deleteInnsynskravFromBestilling(innsynskravBestilling3DTO);
    deleteInnsynskravFromBestilling(innsynskravBestilling4DTO);
  }

  // Each recipient's lateral scan stops at limit + 3 rows, so it truncates with 7 rows per
  // recipient and limit=2
  @Test
  void testEnhetInnsynskravPaginationAcrossRecipients() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    var saksmappeJSON = getSaksmappeJSON();
    var underenhetJournalpostJSON = getJournalpostJSON();
    underenhetJournalpostJSON.put("administrativEnhet", "UNDER");
    saksmappeJSON.put(
        "journalpost", new JSONArray(List.of(getJournalpostJSON(), underenhetJournalpostJSON)));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappe = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostIds =
        getJournalpostList(saksmappe.getId()).getItems().stream()
            .map(JournalpostDTO::getId)
            .toList();
    assertEquals(2, journalpostIds.size());

    // Alternate recipients so their IDs interleave
    var innsynskravJSONList = new ArrayList<JSONObject>();
    for (var i = 0; i < 14; i++) {
      innsynskravJSONList.add(getInnsynskravJSON().put("journalpost", journalpostIds.get(i % 2)));
    }
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    innsynskravBestillingJSON.put("innsynskrav", new JSONArray(innsynskravJSONList));
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    try {
      verifyInnsynskravBestilling(innsynskravBestillingDTO);

      var ascIds =
          innsynskravBestillingDTO.getInnsynskrav().stream()
              .map(ExpandableField::getId)
              .sorted()
              .toList();
      assertEquals(14, ascIds.size());
      var descIds = ascIds.reversed();

      var path = "/enhet/" + journalenhetId + "/innsynskrav?limit=2";
      assertPagesMatch(path, descIds);
      assertPagesMatch(path + "&sortOrder=asc", ascIds);
    } finally {
      assertEquals(HttpStatus.OK, deleteAdmin("/arkiv/" + arkivDTO.getId()).getStatusCode());
      assertEquals(
          HttpStatus.OK,
          deleteAdmin("/innsynskravBestilling/" + innsynskravBestillingDTO.getId())
              .getStatusCode());
      deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
    }
  }

  // Clients import with sortOrder=asc&startingAfter=<last imported ID>, so an order verified late
  // must come after the rows they have already imported
  @Test
  void testEnhetInnsynskravVerifiedLateComesAfterCursor() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("journalpost", new JSONArray(List.of(getJournalpostJSON())));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappe = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    var journalpostId = getJournalpostList(saksmappe.getId()).getItems().getFirst().getId();

    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    innsynskravBestillingJSON.put(
        "innsynskrav",
        new JSONArray(List.of(getInnsynskravJSON().put("journalpost", journalpostId))));
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var lateBestilling = gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    response = post("/innsynskravBestilling", innsynskravBestillingJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var earlyBestilling = gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var lateId = lateBestilling.getInnsynskrav().getFirst().getId();
    var earlyId = earlyBestilling.getInnsynskrav().getFirst().getId();
    assertTrue(lateId.compareTo(earlyId) < 0);

    try {
      var path = "/enhet/" + journalenhetId + "/innsynskrav?sortOrder=asc";
      assertNull(innsynskravRepository.findById(lateId).orElseThrow().getSubmittedAt());
      verifyInnsynskravBestilling(earlyBestilling);
      assertEquals(List.of(earlyId), listInnsynskravIds(path));
      // A cursor from before unconfirmed orders were hidden still pages forward
      assertEquals(List.of(earlyId), listInnsynskravIds(path + "&startingAfter=" + lateId));

      verifyInnsynskravBestilling(lateBestilling);
      var late = innsynskravRepository.findById(lateId).orElseThrow();
      assertEquals(
          innsynskravBestillingRepository
              .findById(lateBestilling.getId())
              .orElseThrow()
              .getVerifiedAt(),
          late.getSubmittedAt());
      assertTrue(late.getAccessibleAfter().isBefore(late.getSubmittedAt()));
      assertEquals(List.of(lateId), listInnsynskravIds(path + "&startingAfter=" + earlyId));
      assertEquals(List.of(earlyId, lateId), listInnsynskravIds(path));

      // Innsynskrav for a deleted Journalpost are left out, in both directions and after a cursor
      assertEquals(HttpStatus.OK, delete("/journalpost/" + journalpostId).getStatusCode());
      var descPath = "/enhet/" + journalenhetId + "/innsynskrav?sortOrder=desc";
      assertEquals(List.of(), listInnsynskravIds(path));
      assertEquals(List.of(), listInnsynskravIds(path + "&startingAfter=" + earlyId));
      assertEquals(List.of(), listInnsynskravIds(descPath));
      assertEquals(List.of(), listInnsynskravIds(descPath + "&startingAfter=" + lateId));
    } finally {
      assertEquals(HttpStatus.OK, deleteAdmin("/arkiv/" + arkivDTO.getId()).getStatusCode());
      for (var bestilling : List.of(lateBestilling, earlyBestilling)) {
        assertEquals(
            HttpStatus.OK,
            deleteAdmin("/innsynskravBestilling/" + bestilling.getId()).getStatusCode());
        deleteInnsynskravFromBestilling(bestilling);
      }
    }
  }

  private void verifyInnsynskravBestilling(InnsynskravBestillingDTO bestilling) throws Exception {
    var secret = innsynskravTestService.getVerificationSecret(bestilling.getId());
    var response = patch("/innsynskravBestilling/" + bestilling.getId() + "/verify/" + secret);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  private List<String> listInnsynskravIds(String path) throws Exception {
    var response = get(path);
    assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
    PaginatedList<InnsynskravDTO> list =
        gson.fromJson(
            response.getBody(), new TypeToken<PaginatedList<InnsynskravDTO>>() {}.getType());
    return list.getItems().stream().map(InnsynskravDTO::getId).toList();
  }

  /**
   * Follows next links to the last page, then previous links back to the first, and asserts both
   * walks yield exactly the expected IDs.
   */
  private void assertPagesMatch(String path, List<String> expectedIds) throws Exception {
    var type = new TypeToken<PaginatedList<InnsynskravDTO>>() {}.getType();
    var forwardIds = new ArrayList<String>();
    PaginatedList<InnsynskravDTO> page = null;
    for (var url = path; url != null; url = page.getNext()) {
      var response = get(url);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      page = gson.fromJson(response.getBody(), type);
      assertTrue(page.getItems().size() <= 2);
      page.getItems().forEach(innsynskrav -> forwardIds.add(innsynskrav.getId()));
    }
    assertEquals(expectedIds, forwardIds);

    // Walk back from the last page, prepending each page
    var backwardIds =
        new ArrayList<String>(page.getItems().stream().map(InnsynskravDTO::getId).toList());
    while (page.getPrevious() != null) {
      var response = get(page.getPrevious());
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      page = gson.fromJson(response.getBody(), type);
      backwardIds.addAll(0, page.getItems().stream().map(InnsynskravDTO::getId).toList());
    }
    assertEquals(expectedIds, backwardIds);
  }

  @Test
  void testEnhetArkiv() throws Exception {
    // Add three Arkiv
    var response = post("/arkiv", getArkivJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkiv1 = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv", getArkivJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkiv2 = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv", getArkivJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkiv3 = gson.fromJson(response.getBody(), ArkivDTO.class);

    // Add Arkiv for another enhet
    response = post("/arkiv", getArkivJSON(), journalenhet2Key);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkiv4 = gson.fromJson(response.getBody(), ArkivDTO.class);

    var type = new TypeToken<PaginatedList<ArkivDTO>>() {}.getType();

    // Make sure journalenhet2 has one arkiv
    response = get("/enhet/" + journalenhet2Id + "/arkiv", journalenhet2Key);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<ArkivDTO> arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(1, arkivList.getItems().size());

    // List arkiv (DESC)
    response = get("/enhet/" + journalenhetId + "/arkiv");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(3, arkivList.getItems().size());
    assertEquals(arkiv1.getId(), arkivList.getItems().get(2).getId());
    assertEquals(arkiv2.getId(), arkivList.getItems().get(1).getId());
    assertEquals(arkiv3.getId(), arkivList.getItems().get(0).getId());

    // List arkiv (DESC) startingAfter
    response = get("/enhet/" + journalenhetId + "/arkiv?startingAfter=" + arkiv2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(1, arkivList.getItems().size());
    assertEquals(arkiv1.getId(), arkivList.getItems().get(0).getId());

    // List arkiv (DESC) endingBefore
    response = get("/enhet/" + journalenhetId + "/arkiv?endingBefore=" + arkiv2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(1, arkivList.getItems().size());
    assertEquals(arkiv3.getId(), arkivList.getItems().get(0).getId());

    // List arkiv (ASC)
    response = get("/enhet/" + journalenhetId + "/arkiv?sortOrder=asc");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(3, arkivList.getItems().size());
    assertEquals(arkiv1.getId(), arkivList.getItems().get(0).getId());
    assertEquals(arkiv2.getId(), arkivList.getItems().get(1).getId());
    assertEquals(arkiv3.getId(), arkivList.getItems().get(2).getId());

    // List arkiv (ASC) startingAfter
    response =
        get("/enhet/" + journalenhetId + "/arkiv?sortOrder=asc&startingAfter=" + arkiv2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(1, arkivList.getItems().size());
    assertEquals(arkiv3.getId(), arkivList.getItems().get(0).getId());

    // List arkiv (ASC) endingBefore
    response =
        get("/enhet/" + journalenhetId + "/arkiv?sortOrder=asc&endingBefore=" + arkiv2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    arkivList = gson.fromJson(response.getBody(), type);
    assertEquals(1, arkivList.getItems().size());
    assertEquals(arkiv1.getId(), arkivList.getItems().get(0).getId());

    // Clean up
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkiv1.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkiv2.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkiv3.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK, delete("/arkiv/" + arkiv4.getId(), journalenhet2Key).getStatusCode());
  }

  // Support enhets with semicolon-separated enhetskode list
  @Test
  @SuppressWarnings("java:S5961") // Allow many asserts
  void addEnhetWithEnhetskodeList() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("enhetskode", "A;B;C  ;  D  ;EFG");
    enhetJSON.put("parent", journalenhetId);
    var underenhet1JSON = getEnhetJSON();
    underenhet1JSON.put("enhetskode", "test 1; test-2 ; test3");
    var underenhet2JSON = getEnhetJSON();
    underenhet2JSON.put("enhetskode", "foo;bar;baz,qux");
    var underenhet3JSON = getEnhetJSON();
    underenhet3JSON.put("enhetskode", "single");
    var underenhet4JSON = getEnhetJSON();
    underenhet4JSON.put("enhetskode", " untrimmed ");

    enhetJSON.put(
        "underenhet",
        new JSONArray(List.of(underenhet1JSON, underenhet2JSON, underenhet3JSON, underenhet4JSON)));
    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    assertEquals(enhetJSON.get("enhetstype").toString(), insertedEnhetDTO.getEnhetstype());
    var enhetId = insertedEnhetDTO.getId();
    var sub1Id = insertedEnhetDTO.getUnderenhet().get(0).getId();
    var sub2Id = insertedEnhetDTO.getUnderenhet().get(1).getId();
    var sub3Id = insertedEnhetDTO.getUnderenhet().get(2).getId();
    var sub4Id = insertedEnhetDTO.getUnderenhet().get(3).getId();

    // Check that we can get the new enhet from the API
    enhetResponse = get("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());

    var arkivJSON = getArkivJSON();
    var arkivResponse = post("/arkiv", arkivJSON);
    var arkivDTO = gson.fromJson(arkivResponse.getBody(), ArkivDTO.class);

    var arkivdelResponse = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(arkivdelResponse.getBody(), ArkivdelDTO.class);

    var saksmappeList = new ArrayList<SaksmappeDTO>();
    // Add a saksmappe with one of the enhetskoder in administrativEnhet
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("administrativEnhet", "A");
    var saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("administrativEnhet", "A");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "B");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "C");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "D");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "EFG");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    // Add a journalpost with one of the enhetskoder in underenhet
    saksmappeJSON.put("administrativEnhet", "test 1");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "test-2");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "test3");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "foo");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub2Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "bar");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub2Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "baz,qux");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub2Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "single");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub3Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "untrimmed");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(sub4Id, saksmappe.getAdministrativEnhetObjekt().getId());

    // Wrong enhetskoder should not match
    saksmappeJSON.put("administrativEnhet", "wrong");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(journalenhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "baz");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(journalenhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "foo,bar");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    saksmappeList.add(saksmappe);
    assertNotNull(saksmappe.getId());
    assertEquals(journalenhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    // Deleting Enhet that still has data will fail.
    enhetResponse = delete("/enhet/" + enhetId);
    assertEquals(HttpStatus.FORBIDDEN, enhetResponse.getStatusCode());

    // Cleanup
    // Must clear out all data owned by enhet first.
    for (SaksmappeDTO saksmappeDTO : saksmappeList) {
      saksmappeResponse = delete("/saksmappe/" + saksmappeDTO.getId());
      assertEquals(HttpStatus.OK, saksmappeResponse.getStatusCode());
    }
    // Delete the enhet
    enhetResponse = delete("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());
    assertEquals(Boolean.TRUE, gson.fromJson(enhetResponse.getBody(), EnhetDTO.class).getDeleted());

    // Delete the Arkiv
    delete("/arkiv/" + arkivDTO.getId());
  }

  @Test
  void testEnhetskodeWithRegexCharacters() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("enhetskode", "Enhet");
    enhetJSON.put("parent", journalenhetId);
    var underenhet1JSON = getEnhetJSON();
    underenhet1JSON.put("enhetskode", "A;(B);\\(C  ;  [D]  ;E{F}G;*|?+.");

    enhetJSON.put("underenhet", new JSONArray(List.of(underenhet1JSON)));
    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var insertedEnhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    assertEquals(enhetJSON.get("enhetstype").toString(), insertedEnhetDTO.getEnhetstype());
    var enhetId = insertedEnhetDTO.getId();
    var sub1Id = insertedEnhetDTO.getUnderenhet().get(0).getId();

    // Check that we can get the new enhet from the API
    enhetResponse = get("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, enhetResponse.getStatusCode());

    var arkivJSON = getArkivJSON();
    var arkivResponse = post("/arkiv", arkivJSON);
    var arkivDTO = gson.fromJson(arkivResponse.getBody(), ArkivDTO.class);
    var arkivdelResponse = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(arkivdelResponse.getBody(), ArkivdelDTO.class);

    // Add a saksmappe with one of the enhetskoder in administr
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("administrativEnhet", "Enhet");
    var saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(enhetId, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "A");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "(B)");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "\\(C");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "[D]");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "E{F}G");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    saksmappeJSON.put("administrativEnhet", "*|?+.");
    saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappe = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe.getId());
    assertEquals(sub1Id, saksmappe.getAdministrativEnhetObjekt().getId());

    delete("/arkiv/" + arkivDTO.getId());
    delete("/enhet/" + enhetId);
  }

  // Test /enhet?query=... and /enhet?orgnummer=...
  @Test
  @SuppressWarnings("java:S5961") // Allow many asserts
  void testListEnhetWithFilters() throws Exception {
    var resultListType = new TypeToken<PaginatedList<EnhetDTO>>() {}.getType();
    // Unique non-digit prefix so the tag cannot accidentally match an orgnummer.
    var tag = "FilterTest" + System.nanoTime();

    // Distinct text marker in each name field, plus one with a marker in
    // enhetskode.
    var enhet1JSON = getEnhetJSON();
    enhet1JSON.put("navn", "navn-" + tag);
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhet1JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet1DTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    var enhet2JSON = getEnhetJSON();
    enhet2JSON.put("navnNynorsk", "nynorsk-" + tag);
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet2JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet2DTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    var enhet3JSON = getEnhetJSON();
    enhet3JSON.put("enhetskode", "kode-" + tag);
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet3JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet3DTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    // Enhet 4 has none of the markers — used to verify the filter excludes
    // non-matches.
    var enhet4JSON = getEnhetJSON();
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet4JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet4DTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    // query matches navn, navnNynorsk and enhetskode — should return enhet1,
    // enhet2, enhet3.
    response = get("/enhet?limit=100&query=" + tag);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<EnhetDTO> list = gson.fromJson(response.getBody(), resultListType);
    var ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet1DTO.getId(), enhet2DTO.getId(), enhet3DTO.getId()), ids);

    // query is case-insensitive.
    response = get("/enhet?limit=100&query=" + tag.toUpperCase());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet1DTO.getId(), enhet2DTO.getId(), enhet3DTO.getId()), ids);

    // query also searches orgnummer (free-text, not exact) — matches the lone
    // enhet4.
    response = get("/enhet?limit=100&query=" + enhet4DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet4DTO.getId()), ids);

    // orgnummer filter — single exact match.
    response = get("/enhet?limit=100&orgnummer=" + enhet1DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet1DTO.getId()), ids);

    // orgnummer filter — multiple values (IN list).
    response =
        get(
            "/enhet?limit=100&orgnummer="
                + enhet1DTO.getOrgnummer()
                + "&orgnummer="
                + enhet3DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet1DTO.getId(), enhet3DTO.getId()), ids);

    // query is irrelevant if orgnummer does not match — combined filters are AND.
    response = get("/enhet?limit=100&query=" + tag + "&orgnummer=" + enhet1DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    ids = list.getItems().stream().map(EnhetDTO::getId).collect(Collectors.toSet());
    assertEquals(Set.of(enhet1DTO.getId()), ids);

    // Combined filters where orgnummer matches but query does not — empty result.
    response = get("/enhet?limit=100&query=" + tag + "&orgnummer=" + enhet4DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    assertEquals(0, list.getItems().size());

    // query that matches nothing.
    response = get("/enhet?limit=100&query=nomatch-" + tag);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    assertEquals(0, list.getItems().size());

    // Cleanup
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet1DTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet2DTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet3DTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet4DTO.getId()).getStatusCode());
  }

  // Test /enhet?ids=... with orgnummer and slug instead of eInnsyn IDs
  @Test
  void testListEnhetByAlternativeIds() throws Exception {
    var resultListType = new TypeToken<PaginatedList<EnhetDTO>>() {}.getType();

    var enhet1JSON = getEnhetJSON();
    enhet1JSON.put("navn", "AlternativeIds" + System.nanoTime());
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhet1JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet1DTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertNotNull(enhet1DTO.getSlug());

    var enhet2JSON = getEnhetJSON();
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet2JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhet2DTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    // Orgnummer and slug both resolve to the canonical ID
    for (var identifier : List.of(enhet1DTO.getOrgnummer(), enhet1DTO.getSlug())) {
      response = get("/enhet?ids=" + identifier);
      assertEquals(HttpStatus.OK, response.getStatusCode());
      PaginatedList<EnhetDTO> list = gson.fromJson(response.getBody(), resultListType);
      assertEquals(1, list.getItems().size(), "Should resolve " + identifier);
      assertEquals(enhet1DTO.getId(), list.getItems().getFirst().getId());
    }

    // Mixed with an eInnsyn ID, keeping the order of the query parameters
    response = get("/enhet?ids=" + enhet2DTO.getId() + "&ids=" + enhet1DTO.getOrgnummer());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<EnhetDTO> list = gson.fromJson(response.getBody(), resultListType);
    assertEquals(2, list.getItems().size());
    assertEquals(enhet2DTO.getId(), list.getItems().get(0).getId());
    assertEquals(enhet1DTO.getId(), list.getItems().get(1).getId());

    // Cleanup
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet1DTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhet2DTO.getId()).getStatusCode());
  }

  // Test sort order, limit, and pagination cursors with /enhet?query=...
  @Test
  @SuppressWarnings("java:S5961") // Allow many asserts
  void testListEnhetFilteredSortAndPagination() throws Exception {
    var resultListType = new TypeToken<PaginatedList<EnhetDTO>>() {}.getType();
    var tag = "FilterPagedTest" + System.nanoTime();

    // Create four enhets that all match the tag in `navn`. IDs are generated in
    // insertion
    // order, so e1 < e2 < e3 < e4 in lexical ID order.
    var enhet1JSON = getEnhetJSON();
    enhet1JSON.put("navn", "e1-" + tag);
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhet1JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var e1 = gson.fromJson(response.getBody(), EnhetDTO.class);

    var enhet2JSON = getEnhetJSON();
    enhet2JSON.put("navn", "e2-" + tag);
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet2JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var e2 = gson.fromJson(response.getBody(), EnhetDTO.class);

    var enhet3JSON = getEnhetJSON();
    enhet3JSON.put("navn", "e3-" + tag);
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet3JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var e3 = gson.fromJson(response.getBody(), EnhetDTO.class);

    var enhet4JSON = getEnhetJSON();
    enhet4JSON.put("navn", "e4-" + tag);
    response = post("/enhet/" + journalenhetId + "/underenhet", enhet4JSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var e4 = gson.fromJson(response.getBody(), EnhetDTO.class);

    var base = "/enhet?query=" + tag;

    // Default sort is desc — newest first.
    response = get(base);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<EnhetDTO> list = gson.fromJson(response.getBody(), resultListType);
    var items = list.getItems();
    assertEquals(4, items.size());
    assertEquals(e4.getId(), items.get(0).getId());
    assertEquals(e3.getId(), items.get(1).getId());
    assertEquals(e2.getId(), items.get(2).getId());
    assertEquals(e1.getId(), items.get(3).getId());

    // sortOrder=asc — oldest first.
    response = get(base + "&sortOrder=asc");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(4, items.size());
    assertEquals(e1.getId(), items.get(0).getId());
    assertEquals(e2.getId(), items.get(1).getId());
    assertEquals(e3.getId(), items.get(2).getId());
    assertEquals(e4.getId(), items.get(3).getId());

    // limit=2 with default desc — first page [e4, e3] and a next cursor.
    response = get(base + "&limit=2");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(2, items.size());
    assertEquals(e4.getId(), items.get(0).getId());
    assertEquals(e3.getId(), items.get(1).getId());
    assertNotNull(list.getNext());

    // desc, startingAfter=e3 — continues with [e2, e1].
    response = get(base + "&startingAfter=" + e3.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(2, items.size());
    assertEquals(e2.getId(), items.get(0).getId());
    assertEquals(e1.getId(), items.get(1).getId());

    // desc, endingBefore=e2 — [e4, e3].
    response = get(base + "&endingBefore=" + e2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(2, items.size());
    assertEquals(e4.getId(), items.get(0).getId());
    assertEquals(e3.getId(), items.get(1).getId());

    // asc, startingAfter=e2 — [e3, e4].
    response = get(base + "&sortOrder=asc&startingAfter=" + e2.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(2, items.size());
    assertEquals(e3.getId(), items.get(0).getId());
    assertEquals(e4.getId(), items.get(1).getId());

    // asc, endingBefore=e3 — [e1, e2].
    response = get(base + "&sortOrder=asc&endingBefore=" + e3.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(2, items.size());
    assertEquals(e1.getId(), items.get(0).getId());
    assertEquals(e2.getId(), items.get(1).getId());

    // limit=1 mid-walk — startingAfter=e3 in asc → just [e4].
    response = get(base + "&sortOrder=asc&limit=1&startingAfter=" + e3.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    list = gson.fromJson(response.getBody(), resultListType);
    items = list.getItems();
    assertEquals(1, items.size());
    assertEquals(e4.getId(), items.get(0).getId());

    // Cleanup
    assertEquals(HttpStatus.OK, delete("/enhet/" + e1.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + e2.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + e3.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/enhet/" + e4.getId()).getStatusCode());
  }

  @Test
  void testGetEnhetByOrgnummer() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("orgnummer", "123456789");
    enhetJSON.put("parent", journalenhetId);
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    var enhetId = enhetDTO.getId();

    // Check that we can get the new enhet from the API
    response = get("/enhet/123456789");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(enhetId, enhetDTO.getId());

    // Delete the enhet
    response = delete("/enhet/" + enhetId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @Test
  void testDeleteEnhetOrSubEnhetWithContent() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("enhetskode", "Enhet");
    enhetJSON.put("parent", journalenhetId);

    var underenhet1JSON = getEnhetJSON();
    underenhet1JSON.put("enhetskode", "Underenhet 1");
    var underenhet2JSON = getEnhetJSON();
    underenhet2JSON.put("enhetskode", "Underenhet 2");
    enhetJSON.put("underenhet", new JSONArray(List.of(underenhet1JSON, underenhet2JSON)));

    var enhetResponse = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, enhetResponse.getStatusCode());
    var enhetDTO = gson.fromJson(enhetResponse.getBody(), EnhetDTO.class);
    assertNotNull(enhetDTO);
    var enhetId = enhetDTO.getId();
    var sub1Id = enhetDTO.getUnderenhet().get(0).getId();
    var sub2Id = enhetDTO.getUnderenhet().get(1).getId();

    // Add contents to both Enhet
    var arkivJSON = getArkivJSON();
    var arkivResponse = post("/arkiv", arkivJSON);
    var arkivDTO = gson.fromJson(arkivResponse.getBody(), ArkivDTO.class);
    assertNotNull(arkivDTO);
    var arkivdelResponse = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(arkivdelResponse.getBody(), ArkivdelDTO.class);

    // Parent Enhet: Saksmappe
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("administrativEnhet", "Enhet");
    assertNotNull(arkivdelDTO);
    var saksmappeResponse = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, saksmappeResponse.getStatusCode());
    var saksmappe1DTO = gson.fromJson(saksmappeResponse.getBody(), SaksmappeDTO.class);
    assertNotNull(saksmappe1DTO);

    // Child 1: Moetemappe
    var moetemappeJSON = getMoetemappeJSON();
    moetemappeJSON.put("utvalg", "Underenhet 1");
    var moetemappeResponse =
        post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", moetemappeJSON);
    assertEquals(HttpStatus.CREATED, moetemappeResponse.getStatusCode());
    var moetemappeDTO = gson.fromJson(moetemappeResponse.getBody(), MoetemappeDTO.class);
    assertNotNull(moetemappeDTO);

    // Child 2: Moetesak without Moetemappe
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("utvalg", "Underenhet 2");
    var moetesakResult = post("/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, moetesakResult.getStatusCode());
    var moetesakDTO = gson.fromJson(moetesakResult.getBody(), MoetesakDTO.class);
    assertNotNull(moetesakDTO);

    // Try deleting all three Enhet, expect 403 Forbidden
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetId).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + sub1Id).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + sub2Id).getStatusCode());

    // Delete content of parent
    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappe1DTO.getId()).getStatusCode());

    // Deleting parent should still fail due to child having content
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetId).getStatusCode());

    // Delete content of child 1
    assertEquals(HttpStatus.OK, delete("/moetemappe/" + moetemappeDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetId).getStatusCode());

    // Delete content of child 2
    assertEquals(HttpStatus.OK, delete("/moetesak/" + moetesakDTO.getId()).getStatusCode());

    // Deleting parent should now work, and all three Enhet should disappear
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhetId).getStatusCode());

    assertEquals(HttpStatus.NOT_FOUND, get("/enhet/" + enhetId).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, get("/enhet/" + sub1Id).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, get("/enhet/" + sub2Id).getStatusCode());

    // cleanup
    assertEquals(HttpStatus.OK, delete("/arkivdel/" + arkivdelDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkivDTO.getId()).getStatusCode());
  }

  /**
   * An Enhet that still handles data (Saksmappe, Moetemappe or Moetesak) cannot be deleted. Once
   * the data is gone, deleting the Enhet cascades to its underenheter and API keys.
   */
  @Test
  void testDeleteEnhetRequiresNoDataAndCascades() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("enhetskode", "CASCADE");
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    // Underenhet of the Enhet
    response = post("/enhet/" + enhetDTO.getId() + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var underenhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    // ApiKey for the Enhet
    response = post("/enhet/" + enhetDTO.getId() + "/apiKey", getApiKeyJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var apiKeyDTO = gson.fromJson(response.getBody(), ApiKeyDTO.class);

    var arkivResponse = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(arkivResponse.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);

    // The Enhet cannot be deleted while it handles a Saksmappe
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("administrativEnhet", "CASCADE");
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(enhetDTO.getId(), saksmappeDTO.getAdministrativEnhetObjekt().getId());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappeDTO.getId()).getStatusCode());

    // The Enhet cannot be deleted while it handles a Moetemappe
    var moetemappeJSON = getMoetemappeJSON();
    moetemappeJSON.put("utvalg", "CASCADE");
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", moetemappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);
    assertEquals(enhetDTO.getId(), moetemappeDTO.getUtvalgObjekt().getId());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/moetemappe/" + moetemappeDTO.getId()).getStatusCode());

    // The Enhet cannot be deleted while it handles a standalone Moetesak
    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("utvalg", "CASCADE");
    response = post("/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(enhetDTO.getId(), moetesakDTO.getUtvalgObjekt().getId());
    assertEquals(HttpStatus.FORBIDDEN, delete("/enhet/" + enhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/moetesak/" + moetesakDTO.getId()).getStatusCode());

    // Without data, the parent Enhet can delete, and underenheter and API keys cascade
    response = delete("/enhet/" + enhetDTO.getId());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/enhet/" + enhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/enhet/" + underenhetDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/apiKey/" + apiKeyDTO.getId()).getStatusCode());

    // cleanup
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkivDTO.getId()).getStatusCode());
  }

  /** Un-verifying the root would lock out every admin key. */
  @Test
  void testRootEnhetCannotBeUnverified() throws Exception {
    var response = patchAdmin("/enhet/" + rootEnhetId, new JSONObject().put("verified", false));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    response = getAdmin("/enhet/" + rootEnhetId);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(true, gson.fromJson(response.getBody(), EnhetDTO.class).getVerified());
  }

  /** Admins see verified on every Enhet, an Enhet sees it on itself, nobody else sees it. */
  @Test
  void testVerifiedIsExposedToAdminsAndSelf() throws Exception {
    var own = gson.fromJson(get("/enhet/" + journalenhetId).getBody(), EnhetDTO.class);
    assertEquals(true, own.getVerified());
    var asAdmin = gson.fromJson(getAdmin("/enhet/" + journalenhet2Id).getBody(), EnhetDTO.class);
    assertEquals(true, asAdmin.getVerified());
    var other = gson.fromJson(get("/enhet/" + journalenhet2Id).getBody(), EnhetDTO.class);
    assertNull(other.getVerified());
    var anon = gson.fromJson(getAnon("/enhet/" + journalenhetId).getBody(), EnhetDTO.class);
    assertNull(anon.getVerified());
  }

  /** Non-admins may echo these fields back unchanged, but only admins can change them. */
  @Test
  void testProtectedFieldsRequireAdmin() throws Exception {
    var response = post("/enhet/" + journalenhetId + "/underenhet", getEnhetJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    var enhetId = enhetDTO.getId();
    var orgnummer = enhetDTO.getOrgnummer();
    assertNull(enhetDTO.getVerified());

    for (var patchJSON :
        List.of(
            new JSONObject().put("orgnummer", "999999999"),
            new JSONObject().put("verified", false))) {
      assertEquals(
          HttpStatus.FORBIDDEN,
          patch("/enhet/" + enhetId, patchJSON).getStatusCode(),
          patchJSON.toString());
    }

    // Unchanged values pass, and a parent still does not see verified
    response = patch("/enhet/" + enhetId, new JSONObject().put("orgnummer", orgnummer));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNull(gson.fromJson(response.getBody(), EnhetDTO.class).getVerified());

    response = patchAdmin("/enhet/" + enhetId, new JSONObject().put("orgnummer", "999999999"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals("999999999", enhetDTO.getOrgnummer());
    assertEquals(true, enhetDTO.getVerified());

    // A verified Enhet directly under a top node cannot make itself a top node either
    response = patch("/enhet/" + journalenhetId, new JSONObject().put("enhetstype", "DUMMYENHET"));
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    response = get("/enhet/" + journalenhetId);
    assertEquals("KOMMUNE", gson.fromJson(response.getBody(), EnhetDTO.class).getEnhetstype());

    // DUMMYENHET is fine below a real Enhet, but only admins can turn it into a top node
    response = patch("/enhet/" + enhetId, new JSONObject().put("enhetstype", "DUMMYENHET"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = patch("/enhet/" + enhetId, new JSONObject().put("parent", rootEnhetId));
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    response = patchAdmin("/enhet/" + enhetId, new JSONObject().put("parent", rootEnhetId));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        rootEnhetId, gson.fromJson(response.getBody(), EnhetDTO.class).getParent().getId());

    assertEquals(HttpStatus.OK, deleteAdmin("/enhet/" + enhetId).getStatusCode());
  }

  /** The administrative flags on an Enhet are persisted and returned. */
  @Test
  void testEnhetAdministrativeFlags() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("visToppnode", true);
    enhetJSON.put("teknisk", true);
    enhetJSON.put("skalKonvertereId", true);
    enhetJSON.put("skalMottaKvittering", true);
    enhetJSON.put("orderXmlVersjon", 2);
    var response = post("/enhet/" + journalenhetId + "/underenhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);

    assertEquals(true, enhetDTO.getVisToppnode());
    assertEquals(true, enhetDTO.getTeknisk());
    assertEquals(true, enhetDTO.getSkalKonvertereId());
    assertEquals(true, enhetDTO.getSkalMottaKvittering());
    assertEquals(2, enhetDTO.getOrderXmlVersjon());

    // cleanup
    assertEquals(HttpStatus.OK, delete("/enhet/" + enhetDTO.getId()).getStatusCode());
  }
}
