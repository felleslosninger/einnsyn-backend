package no.einnsyn.backend.entities.mappe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.moetedokument.models.MoetedokumentDTO;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeDTO;
import no.einnsyn.backend.entities.moetesak.models.MoetesakDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GjelderKommuneTest extends EinnsynControllerTestBase {

  // Organization numbers of Bergen kommune and Askøy kommune
  private static final String BERGEN = "964338531";
  private static final String ASKOEY = "964338442";

  private ArkivDTO arkivDTO;
  private ArkivdelDTO arkivdelDTO;

  @BeforeAll
  void setup() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);

    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
  }

  @AfterAll
  void teardown() throws Exception {
    delete("/arkiv/" + arkivDTO.getId());
  }

  @Test
  void saksmappeStoresGjelderKommuneWithoutDuplicates() throws Exception {
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN, ASKOEY, BERGEN)));

    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(List.of(BERGEN, ASKOEY), saksmappeDTO.getGjelderKommune());

    response = get("/saksmappe/" + saksmappeDTO.getId());
    saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(List.of(BERGEN, ASKOEY), saksmappeDTO.getGjelderKommune());

    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappeDTO.getId()).getStatusCode());
  }

  @Test
  void journalpostKeepsInheritOverrideAndEmptyApart() throws Exception {
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN)));
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // Not set: the value from the Saksmappe applies
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", getJournalpostJSON());
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var inheritingDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    assertNull(inheritingDTO.getGjelderKommune());

    // Its own value overrides the Saksmappe
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("gjelderKommune", new JSONArray(List.of(ASKOEY)));
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var overridingDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    assertEquals(List.of(ASKOEY), overridingDTO.getGjelderKommune());

    // An empty list says the Journalpost concerns no municipality
    journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("gjelderKommune", new JSONArray());
    response = post("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var emptyDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    assertEquals(List.of(), emptyDTO.getGjelderKommune());

    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappeDTO.getId()).getStatusCode());
  }

  @Test
  void moetemappeMoetesakAndMoetedokumentStoreGjelderKommune() throws Exception {
    var moetemappeJSON = getMoetemappeJSON();
    moetemappeJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN, ASKOEY)));
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/moetemappe", moetemappeJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetemappeDTO = gson.fromJson(response.getBody(), MoetemappeDTO.class);
    assertEquals(List.of(BERGEN, ASKOEY), moetemappeDTO.getGjelderKommune());

    var moetesakJSON = getMoetesakJSON();
    moetesakJSON.put("gjelderKommune", new JSONArray(List.of(ASKOEY)));
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetesak", moetesakJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetesakDTO = gson.fromJson(response.getBody(), MoetesakDTO.class);
    assertEquals(List.of(ASKOEY), moetesakDTO.getGjelderKommune());

    var moetedokumentJSON = getMoetedokumentJSON();
    moetedokumentJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN)));
    response = post("/moetemappe/" + moetemappeDTO.getId() + "/moetedokument", moetedokumentJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var moetedokumentDTO = gson.fromJson(response.getBody(), MoetedokumentDTO.class);
    assertEquals(List.of(BERGEN), moetedokumentDTO.getGjelderKommune());

    assertEquals(HttpStatus.OK, delete("/moetemappe/" + moetemappeDTO.getId()).getStatusCode());
  }

  @Test
  void invalidOrgnummerIsRejected() throws Exception {
    for (var invalid : List.of("12345678", "1234567890", "96433853a", "4601")) {
      var saksmappeJSON = getSaksmappeJSON();
      saksmappeJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN, invalid)));
      var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
      assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode(), invalid);
    }
  }

  @Test
  void patchKeepsReplacesOrClearsGjelderKommune() throws Exception {
    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put("gjelderKommune", new JSONArray(List.of(BERGEN)));
    var response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // Leaving the field out keeps the value
    response =
        patch("/saksmappe/" + saksmappeDTO.getId(), new JSONObject().put("beskrivelse", "Ny"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(List.of(BERGEN), saksmappeDTO.getGjelderKommune());

    // A new list replaces the old one
    response =
        patch(
            "/saksmappe/" + saksmappeDTO.getId(),
            new JSONObject().put("gjelderKommune", new JSONArray(List.of(ASKOEY))));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(List.of(ASKOEY), saksmappeDTO.getGjelderKommune());

    // An empty list clears it
    response =
        patch(
            "/saksmappe/" + saksmappeDTO.getId(),
            new JSONObject().put("gjelderKommune", new JSONArray()));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);
    assertEquals(List.of(), saksmappeDTO.getGjelderKommune());

    assertEquals(HttpStatus.OK, delete("/saksmappe/" + saksmappeDTO.getId()).getStatusCode());
  }
}
