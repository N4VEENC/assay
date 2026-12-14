package com.assay;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RespondentAssessmentService {
  private final JdbcTemplate db;

  RespondentAssessmentService(JdbcTemplate db) { this.db = db; }

  List<Map<String, Object>> listFor(Authentication authentication) {
    long userId = Util.uid(authentication);
    String email = email(authentication);
    String sql = "SELECT f.id AS formId,f.title,f.status AS storedStatus,f.link_status AS linkStatus,"
        + "v.opens_at AS opensAt,v.expires_at AS expiresAt,fa.assigned_at AS assignedAt,"
        + "v.id AS publishedVersionId,"
        + "s.id AS submissionId,s.status AS submissionStatus,s.submitted_at AS submittedAt,s.last_saved_at AS lastSavedAt,s.version_id AS submissionVersionId,"
        + "COALESCE(s.version_id,v.id) AS progressVersionId,sv.expires_at AS submissionExpiresAt,sv.settings_json AS submissionSettings,"
        + "(SELECT COUNT(*) FROM questions q WHERE q.version_id=COALESCE(s.version_id,v.id)) AS totalCount,"
        + "(SELECT COUNT(*) FROM answers a WHERE a.submission_id=s.id AND " + Util.HAS + ") AS answeredCount "
        + "FROM form_assignments fa JOIN forms f ON f.id=fa.form_id "
        + "JOIN form_versions v ON v.id=f.published_version_id "
        + "LEFT JOIN submissions s ON s.form_id=f.id AND s.user_id=? "
        + "LEFT JOIN form_versions sv ON sv.id=s.version_id "
        + "WHERE fa.email=? AND f.deleted_at IS NULL ORDER BY fa.assigned_at DESC,f.title";

    List<Map<String, Object>> rows = db.queryForList(sql, userId, email);
    List<Map<String, Object>> result = new ArrayList<>(rows.size());
    for (Map<String, Object> row : rows) {
      String displayStatus = Util.display((String) row.get("storedStatus"), timestamp(row.get("opensAt")), timestamp(row.get("expiresAt")));
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("formId", row.get("formId"));
      item.put("title", row.get("title"));
      item.put("displayStatus", displayStatus);
      item.put("opensAt", row.get("opensAt"));
      item.put("expiresAt", row.get("expiresAt"));
      item.put("assignedAt", row.get("assignedAt"));
      item.put("submissionId", row.get("submissionId"));
      item.put("submissionStatus", row.get("submissionStatus"));
      item.put("answeredCount", number(row.get("answeredCount")));
      item.put("totalCount", number(row.get("totalCount")));
      item.put("submittedAt", row.get("submittedAt"));
      item.put("lastSavedAt", row.get("lastSavedAt"));
      item.put("readOnly", isReadOnly(row.get("storedStatus"), row.get("submissionExpiresAt"), row.get("submissionStatus"), row.get("submissionSettings")));
      item.put("linkActive", "ACTIVE".equals(row.get("linkStatus")));
      item.put("submissionVersionId", row.get("submissionVersionId"));
      item.put("publishedVersionId", row.get("publishedVersionId"));
      item.put("formUpdated", row.get("submissionId")!=null&&!Objects.equals(row.get("submissionVersionId"),row.get("publishedVersionId")));
      result.add(item);
    }

    java.util.Set<Long> included = new java.util.HashSet<>();
    for (Map<String, Object> item : result) included.add(((Number) item.get("formId")).longValue());

    String publicSql = "SELECT f.id AS formId,f.title,f.status AS storedStatus,f.link_status AS linkStatus,"
        + "sv.opens_at AS opensAt,sv.expires_at AS expiresAt,fa.assigned_at AS assignedAt,"
        + "f.published_version_id AS publishedVersionId,"
        + "s.id AS submissionId,s.status AS submissionStatus,s.submitted_at AS submittedAt,s.last_saved_at AS lastSavedAt,"
        + "sv.expires_at AS submissionExpiresAt,sv.settings_json AS submissionSettings,"
        + "(SELECT COUNT(*) FROM questions q WHERE q.version_id=s.version_id) AS totalCount,"
        + "(SELECT COUNT(*) FROM answers a WHERE a.submission_id=s.id AND " + Util.HAS + ") AS answeredCount "
        + "FROM submissions s JOIN forms f ON f.id=s.form_id "
        + "JOIN form_versions sv ON sv.id=s.version_id "
        + "LEFT JOIN form_assignments fa ON fa.form_id=f.id AND fa.email=? "
        + "WHERE s.user_id=? AND f.deleted_at IS NULL ORDER BY s.last_saved_at DESC";

    List<Map<String, Object>> publicRows = db.queryForList(publicSql, email, Util.uid(authentication));
    for (Map<String, Object> row : publicRows) {
      long formId = ((Number) row.get("formId")).longValue();
      if (included.contains(formId)) continue;
      String displayStatus = Util.display((String) row.get("storedStatus"), timestamp(row.get("opensAt")), timestamp(row.get("expiresAt")));
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("formId", row.get("formId"));
      item.put("title", row.get("title"));
      item.put("displayStatus", displayStatus);
      item.put("opensAt", row.get("opensAt"));
      item.put("expiresAt", row.get("expiresAt"));
      item.put("assignedAt", row.get("assignedAt"));
      item.put("submissionId", row.get("submissionId"));
      item.put("submissionStatus", row.get("submissionStatus"));
      item.put("answeredCount", number(row.get("answeredCount")));
      item.put("totalCount", number(row.get("totalCount")));
      item.put("submittedAt", row.get("submittedAt"));
      item.put("lastSavedAt", row.get("lastSavedAt"));
      item.put("readOnly", isReadOnly(row.get("storedStatus"), row.get("submissionExpiresAt"), row.get("submissionStatus"), row.get("submissionSettings")));
      item.put("linkActive", "ACTIVE".equals(row.get("linkStatus")));
      result.add(item);
      included.add(formId);
    }
    return result;
  }

  @Transactional
  Map<String, Object> startAssigned(long formId, Authentication authentication) {
    long userId = Util.uid(authentication);
    String email = email(authentication);
    List<Map<String, Object>> forms = db.queryForList(
        "SELECT f.id,f.status AS storedStatus,f.link_status AS linkStatus,f.published_version_id AS versionId,"
            + "v.opens_at AS opensAt,v.expires_at AS expiresAt "
            + "FROM form_assignments fa JOIN forms f ON f.id=fa.form_id "
            + "JOIN form_versions v ON v.id=f.published_version_id "
            + "WHERE f.id=? AND fa.email=? AND f.deleted_at IS NULL",
        formId, email);
    if (forms.isEmpty()) throw Util.err(404, "Assessment not found");

    Map<String, Object> form = forms.get(0);
    if (!"ACTIVE".equals(form.get("linkStatus"))) throw Util.err(404, "Assessment not found");
    String displayStatus = Util.display((String) form.get("storedStatus"), timestamp(form.get("opensAt")), timestamp(form.get("expiresAt")));
    if ("EXPIRED".equals(displayStatus) || "CLOSED".equals(displayStatus)) throw Util.err(410, "This form is closed.");
    if ("PUBLISHED".equals(displayStatus)) throw Util.err(403, "This form is not open yet.");

    List<Map<String, Object>> existing = db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", formId, userId);
    if (existing.isEmpty()) {
      try {
        long submissionId = Util.insert(db, "INSERT INTO submissions(form_id,version_id,user_id,status) VALUES(?,?,?,'DRAFT')", formId, form.get("versionId"), userId);
        db.update("INSERT INTO submission_events(submission_id,event_type,actor_id) VALUES(?,'CREATED',?)", submissionId, userId);
        return Map.of("submissionId", submissionId, "status", "DRAFT");
      } catch (DuplicateKeyException e) {
        existing = db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", formId, userId);
      }
    }
    if (existing.isEmpty()) throw Util.err(409, "Could not open assessment");
    Map<String,Object> submission=existing.get(0);
    long oldVersion=((Number)submission.get("versionId")).longValue();
    long currentVersion=((Number)form.get("versionId")).longValue();
    if(("DRAFT".equals(submission.get("status"))||"SUBMITTED".equals(submission.get("status")))&&oldVersion!=currentVersion){
      prepareLatestDraft(((Number)submission.get("id")).longValue(),currentVersion,userId);
      return Map.of("submissionId",submission.get("id"),"status",submission.get("status"),"versionNo",form.get("versionId"));
    }
    return Map.of("submissionId", existing.get(0).get("id"), "status", existing.get(0).get("status"));
  }

  private void prepareLatestDraft(long submissionId, long currentVersion, long userId) {
    Map<String,Object> formVersion=db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?",currentVersion);
    Map<String,Object> settings=Util.jsonMap(formVersion.get("settings_json"));
    if(settings!=null&&Boolean.FALSE.equals(settings.get("allowEditAfterSubmit")))throw Util.err(403,"This response is read-only.");

    List<Map<String,Object>> newQuestions=db.queryForList("SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order",currentVersion);
    Map<String,Map<String,Object>> newByKey=new java.util.LinkedHashMap<>();
    for(Map<String,Object>q:newQuestions){newByKey.put(migrationKey(q),q);}

    List<Map<String,Object>> oldAnswers=db.queryForList("SELECT a.*,q.id AS oldQuestionId,q.external_id AS externalId,q.section_id AS oldSectionId,q.dimension_id AS oldDimensionId,q.question_text AS text,q.question_type AS oldType,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName,o.label AS selectedLabel FROM answers a JOIN questions q ON q.id=a.question_id JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=?",submissionId);

    Map<Long,List<Map<String,Object>>> migrationOptions=new java.util.LinkedHashMap<>();
    for (Map<String,Object> oldAnswer : oldAnswers) {
      if (oldAnswer.get("id") != null && Set.of("MULTI","RANKING").contains(String.valueOf(oldAnswer.get("oldType")))) {
        long oldAnswerId=oldAnswer.get("id") instanceof Number n?n.longValue():-1L;
        migrationOptions.put(oldAnswerId,db.queryForList(
            "SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",
            oldAnswerId));
      }
    }

    db.update("DELETE FROM answer_options WHERE answer_id IN (SELECT id FROM answers WHERE submission_id=? )",submissionId);
    db.update("DELETE FROM answers WHERE submission_id=?",submissionId);

    for(Map<String,Object>oldAnswer:oldAnswers){
      String key=migrationKey(oldAnswer);Map<String,Object>newQuestion=newByKey.get(key);
      if(newQuestion==null)continue;
      if(!questionsUnchanged(oldAnswer,newQuestion))continue;
      String newType=String.valueOf(newQuestion.get("type"));
      long newQuestionId=((Number)newQuestion.get("id")).longValue();
      Object sel=null;
      if(!Set.of("MULTI","RANKING").contains(newType)&&oldAnswer.get("selected_option_id")!=null){
        String label=Objects.toString(oldAnswer.get("selectedLabel"),"");List<Long>ids=db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,newQuestionId,label);if(!ids.isEmpty())sel=ids.get(0);
      }
      long answerId=Util.insert(db,"INSERT INTO answers(submission_id,question_id,value_text,value_number,value_date,selected_option_id,remarks,state) VALUES(?,?,?,?,?,?,?,?)",submissionId,newQuestionId,oldAnswer.get("value_text"),oldAnswer.get("value_number"),oldAnswer.get("value_date"),sel,oldAnswer.get("remarks"),oldAnswer.get("state"));
      if(Set.of("MULTI","RANKING").contains(newType)){
        long oldAnswerId=oldAnswer.get("id") instanceof Number n?n.longValue():-1L;
        List<Map<String,Object>> selected=migrationOptions.getOrDefault(oldAnswerId,List.of());
        int fallbackRank=1;
        for(Map<String,Object> option:selected){
          List<Long> newIds=db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,newQuestionId,option.get("label"));
          if(!newIds.isEmpty()){
            int rank=fallbackRank;
            if("RANKING".equals(newType)&&option.get("rank_no") instanceof Number number)rank=number.intValue();
            db.update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",answerId,newIds.get(0),rank);
            fallbackRank++;
          }
        }
      }
    }
    List<Map<String,Object>> submissionState=db.queryForList("SELECT status,submitted_at AS submittedAt FROM submissions WHERE id=?",submissionId);
    String existingStatus=submissionState.isEmpty()?"DRAFT":Objects.toString(submissionState.get(0).get("status"),"DRAFT");
    Object submittedAt=submissionState.isEmpty()?null:submissionState.get(0).get("submittedAt");
    if(!"SUBMITTED".equals(existingStatus))submittedAt=null;
    db.update("UPDATE submissions SET version_id=?,status=?,submitted_at=?,row_version=row_version+1,last_saved_at=? WHERE id=?",currentVersion,existingStatus,submittedAt,Timestamp.from(Instant.now()),submissionId);
    db.update("INSERT INTO submission_events(submission_id,event_type,actor_id,detail_json) VALUES(?,'EDITED',?,?)",submissionId,userId,"{\"newVersionId\":"+currentVersion+"}");
  }

  private boolean questionsUnchanged(Map<String,Object> oldQuestion,Map<String,Object> newQuestion){
    if(!Objects.toString(oldQuestion.get("externalId"),"").trim().equals(Objects.toString(newQuestion.get("externalId"),"").trim()))return false;
    if(!Objects.equals(oldQuestion.get("text"),newQuestion.get("text")))return false;
    if(!Objects.toString(oldQuestion.get("oldType")!=null?oldQuestion.get("oldType"):oldQuestion.get("type"),"").equals(Objects.toString(newQuestion.get("type"),"")))return false;
    if(!Objects.equals(oldQuestion.get("helpText"),newQuestion.get("helpText")))return false;
    if(!mandatoryValue(oldQuestion.get("mandatory")).equals(mandatoryValue(newQuestion.get("mandatory"))))return false;
    if(!jsonEqual(oldQuestion.get("validation"),newQuestion.get("validation")))return false;
    if(!jsonEqual(oldQuestion.get("config"),newQuestion.get("config")))return false;
    long oldId=oldQuestion.get("oldQuestionId") instanceof Number n?n.longValue():-1L;
    long newId=newQuestion.get("id") instanceof Number n?n.longValue():-1L;
    return optionSignature(oldId).equals(optionSignature(newId));
  }

  private String optionSignature(long questionId){
    if(questionId<0)return "";
    List<Map<String,Object>>options=db.queryForList("SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order",questionId);
    StringBuilder signature=new StringBuilder();
    for(Map<String,Object>option:options){
      signature.append(Objects.toString(option.get("label"),"")).append('|')
        .append(normalizedScore(option.get("score"))).append('|')
        .append(normalizedIsNa(option.get("is_na"))).append(';');
    }
    return signature.toString();
  }

  private String normalizedScore(Object value){
    if(value==null)return "";
    try{java.math.BigDecimal decimal=new java.math.BigDecimal(Objects.toString(value,""));return decimal.stripTrailingZeros().toPlainString();
    }
    catch(RuntimeException ignored){return Objects.toString(value,"").trim();}
  }

  private String normalizedIsNa(Object value){
    if(value==null)return "false";
    if(value instanceof Boolean b)return b?"true":"false";
    if(value instanceof Number n)return n.intValue()!=0?"true":"false";
    String text=Objects.toString(value,"").trim().toLowerCase(Locale.ROOT);
    return "true".equals(text)||"1".equals(text)||"yes".equals(text)?"true":"false";
  }

  private String migrationKey(Map<String,Object> question) {
    String externalId=Objects.toString(question.get("externalId"),"").trim();
    if(!externalId.isEmpty())return "external:"+externalId;
    return "fingerprint:"+Objects.toString(question.get("sectionCode"),"").trim()+"|"
      +Objects.toString(question.get("dimensionName"),"").trim()+"|"
      +Objects.toString(question.get("text"),"").trim()+"|"
      +Objects.toString(question.get("oldType")!=null?question.get("oldType"):question.get("type"),"").trim();
  }

  private String email(Authentication authentication) {
    return Util.claim(authentication, "email").trim().toLowerCase(Locale.ROOT);
  }

  private Timestamp timestamp(Object value) { return value instanceof Timestamp t ? t : null; }
  private int number(Object value) { return value instanceof Number n ? n.intValue() : 0; }

  private boolean isReadOnly(Object storedStatus, Object submissionExpiresAt, Object submissionStatus, Object settingsValue) {
    Timestamp expiresAt = timestamp(submissionExpiresAt);
    if ("CLOSED".equals(storedStatus) || (expiresAt != null && expiresAt.toInstant().isBefore(Instant.now()))) return true;
    if (!"SUBMITTED".equals(submissionStatus)) return false;
    Map<String, Object> settings = Util.jsonMap(settingsValue);
    return settings != null && Boolean.FALSE.equals(settings.get("allowEditAfterSubmit"));
  }

  private Boolean mandatoryValue(Object value){
    return Boolean.TRUE.equals(value) || (value instanceof Number n && n.intValue()!=0);
  }

  private boolean jsonEqual(Object oldValue,Object newValue){
    if(oldValue==null&&newValue==null)return true;
    if(oldValue==null||newValue==null)return false;
    Map<String,Object> oldMap=Util.jsonMap(oldValue);
    Map<String,Object> newMap=Util.jsonMap(newValue);
    if(oldMap!=null||newMap!=null)return oldMap!=null&&newMap!=null&&oldMap.equals(newMap);
    return Objects.toString(oldValue,"").trim().equals(Objects.toString(newValue,"").trim());
  }
}
