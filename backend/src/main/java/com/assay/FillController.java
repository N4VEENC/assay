package com.assay;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class FillController {
  final JdbcTemplate db;
  FillController(JdbcTemplate db) { this.db = db; }

  Map<String, Object> formByToken(String token) {
    List<Map<String, Object>> r = db.queryForList("SELECT f.id,f.title,f.description,f.status,f.published_version_id AS vid,v.opens_at,v.expires_at FROM forms f JOIN form_versions v ON v.id=f.published_version_id WHERE f.share_token=? AND f.link_status='ACTIVE' AND f.deleted_at IS NULL", token);
    if (r.isEmpty()) throw Util.err(404, "This link is not valid");
    return r.get(0);
  }

  String status(Map<String, Object> f) {
    String s = Util.display((String) f.get("status"), (Timestamp) f.get("opens_at"), (Timestamp) f.get("expires_at"));
    return s.equals("PUBLISHED") ? "NOT_OPEN" : s;
  }

  @GetMapping("/public/forms/{token}")
  Map<String, Object> info(@PathVariable String token) {
    Map<String, Object> f = formByToken(token);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("title", f.get("title")); m.put("description", f.get("description")); m.put("displayStatus", status(f));
    m.put("opensAt", f.get("opens_at")); m.put("expiresAt", f.get("expires_at"));
    Integer assigned=db.queryForObject("SELECT COUNT(*) FROM form_assignments WHERE form_id=?",Integer.class,f.get("id"));m.put("requiresInvite",assigned!=null&&assigned>0);
    return m;
  }

  @PostMapping("/fill/{token}/start")
  Map<String, Object> start(@PathVariable String token, Authentication a) {
    Map<String, Object> f = formByToken(token);
    String s = status(f);
    if (s.equals("EXPIRED") || s.equals("CLOSED")) throw Util.err(410, "This form is closed.");
    if (s.equals("NOT_OPEN")) throw Util.err(403, "This form is not open yet.");
    long fid = ((Number) f.get("id")).longValue(), uid = Util.uid(a);
    Integer inv = db.queryForObject("SELECT COUNT(*) FROM form_assignments WHERE form_id=?", Integer.class, fid);
    if (inv != null && inv > 0 && db.queryForList("SELECT id FROM form_assignments WHERE form_id=? AND email=?", fid, Util.claim(a, "email").toLowerCase()).isEmpty())
      throw Util.err(403, "You are not invited to this form.");
    List<Map<String, Object>> ex = db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", fid, uid);
    if (ex.isEmpty()) {
      try {
        long id = Util.insert(db, "INSERT INTO submissions(form_id,version_id,user_id,status) VALUES(?,?,?,'DRAFT')", fid, f.get("vid"), uid);
        db.update("INSERT INTO submission_events(submission_id,event_type,actor_id) VALUES(?,'CREATED',?)", id, uid);
        return Map.of("submissionId", id, "status", "DRAFT");
      } catch (DuplicateKeyException e) { ex = db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?", fid, uid); }
    }
    if (!ex.isEmpty() && (("DRAFT".equals(ex.get(0).get("status"))||"SUBMITTED".equals(ex.get(0).get("status"))) && ((Number)ex.get(0).get("versionId")).longValue()!=((Number)f.get("vid")).longValue())) {
      preparePublicLatestDraft(((Number)ex.get(0).get("id")).longValue(),((Number)f.get("vid")).longValue(),uid);
      ex=db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?",fid,uid);
    }
    return Map.of("submissionId", ex.get(0).get("id"), "status", ex.get(0).get("status"));
  }

  Map<String, Object> mine(long id, Authentication a) {
    List<Map<String, Object>> r = db.queryForList("SELECT s.id,s.form_id,s.version_id,s.status,s.row_version,f.title,f.status AS fstatus,f.deleted_at,f.published_version_id AS publishedVersionId,v.version_no,v.expires_at,v.opens_at,v.settings_json FROM submissions s JOIN forms f ON f.id=s.form_id JOIN form_versions v ON v.id=s.version_id WHERE s.id=? AND s.user_id=?", id, Util.uid(a));
    if (r.isEmpty()) throw Util.err(404, "Not found");
    if (r.get(0).get("deleted_at") != null) throw Util.err(410, "This form is closed.");
    return r.get(0);
  }

  boolean closed(Map<String, Object> s) {
    Timestamp e = (Timestamp) s.get("expires_at");
    if("CLOSED".equals(s.get("fstatus")) || (e != null && e.toInstant().isBefore(Instant.now())))return true;
    if("SUBMITTED".equals(s.get("status"))){Map<String,Object> settings=Util.jsonMap(s.get("settings_json"));return settings!=null&&Boolean.FALSE.equals(settings.get("allowEditAfterSubmit"));}
    return false;
  }

  @GetMapping("/submissions/{id}")
  Map<String, Object> get(@PathVariable long id, Authentication a) {
    Map<String, Object> s = mine(id, a);
    long publishedVersion = ((Number) s.get("publishedVersionId")).longValue();
    long submissionVersion = ((Number) s.get("version_id")).longValue();
    boolean formUpdated = publishedVersion != submissionVersion;
    Map<String,Object> settings = Util.jsonMap(s.get("settings_json"));
    boolean submittedEditable = "SUBMITTED".equals(s.get("status"))
        && (settings == null || !Boolean.FALSE.equals(settings.get("allowEditAfterSubmit")));
    if (publishedVersion != submissionVersion && ("DRAFT".equals(s.get("status")) || submittedEditable)) {
      preparePublicLatestDraft(id, publishedVersion, Util.uid(a));
      s = mine(id, a);
    }
    long vid = ((Number) s.get("version_id")).longValue();
    List<Map<String, Object>> secs = db.queryForList("SELECT id,code,name FROM sections WHERE version_id=? ORDER BY sort_order", vid);
    List<Map<String, Object>> qs = db.queryForList("SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,d.name AS dimensionName,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config FROM questions q JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY q.sort_order", vid);
    List<Map<String, Object>> os = db.queryForList("SELECT o.id,o.question_id AS qid,o.label,o.is_na AS isNa FROM question_options o JOIN questions q ON q.id=o.question_id WHERE q.version_id=? ORDER BY o.sort_order", vid);
    List<Map<String, Object>> ans = db.queryForList("SELECT * FROM answers WHERE submission_id=?", id);
    List<Map<String, Object>> ao = db.queryForList("SELECT ao.answer_id,ao.option_id FROM answer_options ao JOIN answers a ON a.id=ao.answer_id WHERE a.submission_id=? ORDER BY ao.rank_no", id);
    Map<Object, Map<String, Object>> byQ = new HashMap<>();
    for (Map<String, Object> a1 : ans) {
      List<Object> ids = new ArrayList<>();
      if (a1.get("selected_option_id") != null) ids.add(a1.get("selected_option_id"));
      for (Map<String, Object> x : ao) if (x.get("answer_id").equals(a1.get("id"))) ids.add(x.get("option_id"));
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("questionId", a1.get("question_id")); m.put("state", "DRAFT".equals(a1.get("state")) ? "ANSWERED" : a1.get("state")); m.put("optionIds", ids);
      m.put("text", a1.get("value_text")); m.put("number", a1.get("value_number")); m.put("date", a1.get("value_date") == null ? null : a1.get("value_date").toString()); m.put("remarks", a1.get("remarks"));
      byQ.put(a1.get("question_id"), m);
    }
    for (Map<String, Object> q : qs) {
      q.put("validation",Util.jsonMap(q.get("validation")));q.put("config",Util.jsonMap(q.get("config")));
      q.put("options", os.stream().filter(o -> o.get("qid").equals(q.get("id"))).toList());
      q.put("answer", byQ.get(q.get("id")));
    }
    for (Map<String, Object> sec : secs) sec.put("questions", qs.stream().filter(q -> q.get("sectionId").equals(sec.get("id"))).toList());
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id); m.put("formTitle", s.get("title")); m.put("status", s.get("status")); m.put("rowVersion", s.get("row_version"));
    settings=Util.jsonMap(s.get("settings_json"));
    publishedVersion = ((Number) s.get("publishedVersionId")).longValue();
    m.put("formId",s.get("form_id"));m.put("versionNo", s.get("version_no")); m.put("expiresAt", s.get("expires_at")); m.put("readOnly", closed(s));m.put("allowEditAfterSubmit",settings==null||!Boolean.FALSE.equals(settings.get("allowEditAfterSubmit"))); m.put("sections", secs);m.put("publishedVersionId",publishedVersion);m.put("formUpdated",formUpdated);m.put("changes",formUpdated?changes(submissionVersion,publishedVersion):List.of());
    return m;
  }

  @PutMapping("/submissions/{id}/answers")
  @Transactional
  public Map<String, Object> save(@PathVariable long id, @RequestBody Map<String, List<Map<String, Object>>> body, @RequestHeader(value = "If-Match", required = false) String im, Authentication a) {
    Map<String, Object> s = mine(id, a);
    if(s.get("publishedVersionId")!=null&&((Number)s.get("publishedVersionId")).longValue()!=((Number)s.get("version_id")).longValue())throw Util.err(409,"The form was updated. Reload and review the latest version before continuing.");
    if (closed(s)) throw Util.err(410, "This form is closed.");
    if (im != null && !im.replace("\"", "").equals(String.valueOf(s.get("row_version")))) throw Util.err(409, "Updated elsewhere");
    long vid = ((Number) s.get("version_id")).longValue();
    for (Map<String, Object> m : body.getOrDefault("answers", List.of())) {
      long qid = ((Number) m.get("questionId")).longValue();
      List<Map<String, Object>> q = db.queryForList("SELECT question_type,validation_json,config_json FROM questions WHERE id=? AND version_id=?", qid, vid);
      if (q.isEmpty()) throw Util.err(400, "Unknown question " + qid);
      String type = (String) q.get(0).get("question_type");Map<String,Object> validation=Util.jsonMap(q.get(0).get("validation_json")),config=Util.jsonMap(q.get(0).get("config_json"));
      List<?> ids = m.get("optionIds") instanceof List<?> l ? l : List.of();
      String text = m.get("text") == null || m.get("text").toString().isBlank() ? null : m.get("text").toString();
      BigDecimal num;Date date;try{num=m.get("number")==null||m.get("number").toString().isBlank()?null:new BigDecimal(m.get("number").toString());date=m.get("date")==null||m.get("date").toString().isBlank()?null:Date.valueOf(m.get("date").toString());}catch(Exception e){throw Util.err(400,"Invalid number or date value");}
      String remarks = m.get("remarks") == null || m.get("remarks").toString().isBlank() ? null : m.get("remarks").toString();
      String state = m.get("state") == null ? "ANSWERED" : m.get("state").toString();
      boolean multi = type.equals("MULTI") || type.equals("RANKING");
      if(!Set.of("ANSWERED","REVIEW").contains(state))throw Util.err(400,"Invalid answer state");
      if(!multi&&ids.size()>1)throw Util.err(400,"Only one option may be selected");
      if(!List.of("SINGLE","MULTI","DROPDOWN","YES_NO","LIKERT","RANKING").contains(type)&&!ids.isEmpty())throw Util.err(400,"This question does not accept options");
      Set<Long> unique=new HashSet<>();for(Object raw:ids){if(!(raw instanceof Number n)||!unique.add(n.longValue()))throw Util.err(400,"Invalid or duplicate option");}
      if(!ids.isEmpty()){List<Map<String,Object>> options=db.queryForList("SELECT id,label FROM question_options WHERE question_id=?",qid);Set<Long> allowed=new HashSet<>();for(Map<String,Object> option:options)allowed.add(((Number)option.get("id")).longValue());for(Object raw:ids)if(!allowed.contains(((Number)raw).longValue()))throw Util.err(400,"Option does not belong to question");if(type.equals("MULTI")&&noneSelectedWithOtherOptions(ids,options))throw Util.err(400,"None cannot be selected with other options");}
      validateAnswer(type,validation,config,text,num,date,remarks,(!ids.isEmpty()||text!=null||num!=null||date!=null));
      db.update("DELETE FROM answers WHERE submission_id=? AND question_id=?", id, qid);
      boolean value = !ids.isEmpty() || text != null || num != null || date != null;
      if (!value && remarks == null && state.equals("ANSWERED")) continue;
      Object sel = !multi && !ids.isEmpty() ? ((Number) ids.get(0)).longValue() : null;
      long aid = Util.insert(db, "INSERT INTO answers(submission_id,question_id,value_text,value_number,value_date,selected_option_id,remarks,state) VALUES(?,?,?,?,?,?,?,?)", id, qid, text, num, date, sel, remarks, state);
      if (multi) for (int i = 0; i < ids.size(); i++) db.update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)", aid, ((Number) ids.get(i)).longValue(), i + 1);
    }
    int updated=db.update("UPDATE submissions SET row_version=row_version+1,last_saved_at=? WHERE id=? AND row_version=?", Timestamp.from(Instant.now()), id, s.get("row_version"));if(updated!=1)throw Util.err(409,"Updated elsewhere");
    Integer done = db.queryForObject("SELECT COUNT(*) FROM answers a WHERE a.submission_id=? AND " + Util.HAS, Integer.class, id);
    Integer total = db.queryForObject("SELECT COUNT(*) FROM questions WHERE version_id=?", Integer.class, vid);
    return Map.of("rowVersion", db.queryForObject("SELECT row_version FROM submissions WHERE id=?", Integer.class, id), "answeredCount", done, "totalCount", total);
  }

  static boolean noneSelectedWithOtherOptions(List<?> selectedIds,List<Map<String,Object>> options){
    if(selectedIds.size()<2)return false;
    Set<Long> noneIds=new HashSet<>();
    for(Map<String,Object> option:options){if(Objects.toString(option.get("label"),"").trim().matches("(?i)^none(?:\\b|$).*")&&option.get("id") instanceof Number id)noneIds.add(id.longValue());}
    return selectedIds.stream().filter(Number.class::isInstance).map(Number.class::cast).map(Number::longValue).anyMatch(noneIds::contains);
  }

  void validateAnswer(String type,Map<String,Object> v,Map<String,Object> c,String text,BigDecimal n,Date d,String remarks,boolean hasValue){
    if(hasValue&&v!=null&&Boolean.TRUE.equals(v.get("requireComment"))&&(remarks==null||remarks.isBlank()))throw Util.err(400,"A comment is required");
    if(text!=null&&!List.of("SHORT","LONG","EMAIL","TIME","NUMBER","SCALE").contains(type))throw Util.err(400,"This question does not accept text");
    if(text!=null&&List.of("SHORT","LONG","EMAIL").contains(type)){int len=text.length();if(v!=null&&v.get("minLength") instanceof Number min&&len<min.intValue())throw Util.err(400,"Answer is shorter than allowed");if(v!=null&&v.get("maxLength") instanceof Number max&&len>max.intValue())throw Util.err(400,"Answer is longer than allowed");}
    if(text!=null&&type.equals("EMAIL")&&!text.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))throw Util.err(400,"Enter a valid email address");
    if(text!=null&&type.equals("TIME")&&!text.matches("^(?:[01]\\d|2[0-3]):[0-5]\\d$"))throw Util.err(400,"Enter a valid time");
    if(text!=null&&type.equals("SCALE")){if(n!=null)throw Util.err(400,"Choose one scale response");List<?> special=c!=null&&c.get("specialOptions") instanceof List<?> list?list:List.of();boolean allowed=special.stream().filter(Map.class::isInstance).map(Map.class::cast).anyMatch(option->Objects.equals(text,option.get("value")));if(!allowed)throw Util.err(400,"This response is not available for the scale");}
    if(text!=null&&type.equals("NUMBER")&&text.equals("DONT_KNOW")&&(c==null||!Boolean.TRUE.equals(c.get("allowDontKnow"))))throw Util.err(400,"Don't know is not allowed");
    if(n!=null){if(Set.of("SCALE","RATING","NPS","NUMBER").contains(type)){double min=type.equals("NPS")?0:type.equals("SCALE")&&c!=null&&c.get("min") instanceof Number x?x.doubleValue():1;double max=type.equals("NPS")?10:type.equals("SCALE")&&c!=null&&c.get("max") instanceof Number x?x.doubleValue():type.equals("NUMBER")?Double.POSITIVE_INFINITY:5;if(type.equals("NUMBER")&&v!=null&&v.get("min") instanceof Number x)min=x.doubleValue();if(type.equals("NUMBER")&&v!=null&&v.get("max") instanceof Number x)max=x.doubleValue();if(n.doubleValue()<min||n.doubleValue()>max)throw Util.err(400,"Number is outside the allowed range");if((type.equals("SCALE")||type.equals("NUMBER")&&v!=null&&Boolean.TRUE.equals(v.get("integerOnly")))&&n.stripTrailingZeros().scale()>0)throw Util.err(400,"Enter a whole number");}}
    if(d!=null&&type.equals("DATE")&&v!=null){if(v.get("minDate")!=null&&d.toString().compareTo(v.get("minDate").toString())<0)throw Util.err(400,"Date is earlier than allowed");if(v.get("maxDate")!=null&&d.toString().compareTo(v.get("maxDate").toString())>0)throw Util.err(400,"Date is later than allowed");}
    if(n!=null&&!Set.of("NUMBER","SCALE","RATING","NPS").contains(type))throw Util.err(400,"This question does not accept a number");
    if(d!=null&&!type.equals("DATE"))throw Util.err(400,"This question does not accept a date");
  }

  @PostMapping("/submissions/{id}/submit")
  @Transactional
  ResponseEntity<Map<String, Object>> submit(@PathVariable long id, Authentication a) {
    Map<String, Object> s = mine(id, a);
    if (closed(s)) throw Util.err(410, "This form is closed.");
    if(s.get("publishedVersionId")!=null&&((Number)s.get("publishedVersionId")).longValue()!=((Number)s.get("version_id")).longValue())throw Util.err(409,"The form was updated. Reload and review the latest version before continuing.");
    List<Map<String, Object>> missing = db.queryForList("SELECT q.id AS questionId,q.external_id AS externalId,'REQUIRED' AS reason FROM questions q WHERE q.version_id=? AND q.mandatory=1 AND NOT EXISTS(SELECT 1 FROM answers a WHERE a.submission_id=? AND a.question_id=q.id AND " + Util.HAS + ") ORDER BY q.sort_order", s.get("version_id"), id);
    if (!missing.isEmpty()) return ResponseEntity.status(422).body(Map.of("status", 422, "message", "Required answers missing", "fieldErrors", List.of(), "missing", missing));
    Timestamp now = Timestamp.from(Instant.now());
    db.update("UPDATE submissions SET status='SUBMITTED',submitted_at=COALESCE(submitted_at,?),last_saved_at=? WHERE id=?", now, now, id);
    db.update("INSERT INTO submission_events(submission_id,event_type,actor_id) VALUES(?,'SUBMITTED',?)", id, Util.uid(a));
    return ResponseEntity.ok(Map.of("status", "SUBMITTED", "submittedAt", now));
  }

  private List<Map<String,Object>> changes(long oldVersion,long newVersion){
    List<Map<String,Object>> oldQ=db.queryForList("SELECT id,external_id AS externalId,question_text AS text,question_type AS type,mandatory,config_json AS config FROM questions WHERE version_id=?",oldVersion);
    List<Map<String,Object>> newQ=db.queryForList("SELECT id,external_id AS externalId,question_text AS text,question_type AS type,mandatory,config_json AS config FROM questions WHERE version_id=?",newVersion);
    Map<String,Map<String,Object>> newById=new LinkedHashMap<>();for(Map<String,Object>q:newQ)newById.put(Objects.toString(q.get("externalId"),"Q"+q.get("id")),q);
    Map<String,Map<String,Object>> oldById=new LinkedHashMap<>();for(Map<String,Object>q:oldQ)oldById.put(Objects.toString(q.get("externalId"),"Q"+q.get("id")),q);
    List<Map<String,Object>> result=new ArrayList<>();
    for(Map<String,Object>n:newQ){String key=Objects.toString(n.get("externalId"),"Q"+n.get("id"));Map<String,Object>o=oldById.get(key);if(o==null){Map<String,Object>x=new LinkedHashMap<>();x.put("externalId",key);x.put("type","NEW");x.put("message","New question");result.add(x);continue;}List<String>changes=new ArrayList<>();if(!Objects.toString(o.get("text"),"").equals(Objects.toString(n.get("text"),"")))changes.add("Question text changed");if(!Objects.toString(o.get("type"),"").equals(Objects.toString(n.get("type"),"")))changes.add("Question type changed");if(!Objects.toString(o.get("mandatory"),"").equals(Objects.toString(n.get("mandatory"),"")))changes.add("Required setting changed");List<String>oldOptions=db.queryForList("SELECT label FROM question_options WHERE question_id=? ORDER BY sort_order",String.class,o.get("id"));List<String>newOptions=db.queryForList("SELECT label FROM question_options WHERE question_id=? ORDER BY sort_order",String.class,n.get("id"));if(!oldOptions.equals(newOptions))changes.add("Options changed");if("SCALE".equals(n.get("type"))&&!jsonEqual(o.get("config"),n.get("config")))changes.add("Scale labels or responses changed");if(!changes.isEmpty()){Map<String,Object>x=new LinkedHashMap<>();x.put("externalId",key);x.put("type","UPDATED");x.put("message",String.join(" · ",changes));result.add(x);}}
    for(Map<String,Object>o:oldQ){String key=Objects.toString(o.get("externalId"),"Q"+o.get("id"));if(!newById.containsKey(key)){Map<String,Object>x=new LinkedHashMap<>();x.put("externalId",key);x.put("type","REMOVED");x.put("message","Question removed");result.add(x);}}
    return result;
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
    try{java.math.BigDecimal decimal=new java.math.BigDecimal(Objects.toString(value,""));return decimal.stripTrailingZeros().toPlainString();}
    catch(RuntimeException ignored){return Objects.toString(value,"").trim();}
  }

  private String normalizedIsNa(Object value){
    if(value==null)return "false";
    if(value instanceof Boolean b)return b?"true":"false";
    if(value instanceof Number n)return n.intValue()!=0?"true":"false";
    String text=Objects.toString(value,"").trim().toLowerCase(Locale.ROOT);
    return "true".equals(text)||"1".equals(text)||"yes".equals(text)?"true":"false";
  }

  private void preparePublicLatestDraft(long submissionId,long currentVersion,long uid){
    List<Map<String,Object>>oldAnswers=db.queryForList("SELECT a.*,q.id AS oldQuestionId,q.external_id AS externalId,q.section_id AS oldSectionId,q.dimension_id AS oldDimensionId,q.question_text AS text,q.question_type AS oldType,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName,o.label AS selectedLabel FROM answers a JOIN questions q ON q.id=a.question_id JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=?",submissionId);
    List<Map<String,Object>>newQuestions=db.queryForList("SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order",currentVersion);
    Map<String,Map<String,Object>>newByKey=new LinkedHashMap<>();
    for(Map<String,Object>q:newQuestions)newByKey.put(migrationKey(q),q);
    Map<Long,List<Map<String,Object>>>migrationOptions=new LinkedHashMap<>();
    for(Map<String,Object>oldAnswer:oldAnswers){
      if(oldAnswer.get("id")!=null&&Set.of("MULTI","RANKING").contains(String.valueOf(oldAnswer.get("oldType")))){
        long oldAnswerId=((Number)oldAnswer.get("id")).longValue();
        migrationOptions.put(oldAnswerId,db.queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",oldAnswerId));
      }
    }
    db.update("DELETE FROM answer_options WHERE answer_id IN (SELECT id FROM answers WHERE submission_id=? )",submissionId);
    db.update("DELETE FROM answers WHERE submission_id=?",submissionId);
    for(Map<String,Object>oldAnswer:oldAnswers){
      Map<String,Object>newQuestion=newByKey.get(migrationKey(oldAnswer));
      if(newQuestion==null)continue;
      if(!questionsUnchanged(oldAnswer,newQuestion))continue;
      String newType=String.valueOf(newQuestion.get("type"));
      long qid=((Number)newQuestion.get("id")).longValue();
      Object selected=null;
      if(!Set.of("MULTI","RANKING").contains(newType)&&oldAnswer.get("selected_option_id")!=null){
        List<Long>ids=db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,qid,oldAnswer.get("selectedLabel"));
        if(!ids.isEmpty())selected=ids.get(0);
      }
      long aid=Util.insert(db,"INSERT INTO answers(submission_id,question_id,value_text,value_number,value_date,selected_option_id,remarks,state) VALUES(?,?,?,?,?,?,?,?)",submissionId,qid,oldAnswer.get("value_text"),oldAnswer.get("value_number"),oldAnswer.get("value_date"),selected,oldAnswer.get("remarks"),oldAnswer.get("state"));
      if(Set.of("MULTI","RANKING").contains(newType)){
        long oldAnswerId=oldAnswer.get("id") instanceof Number n?n.longValue():-1L;
        int fallbackRank=1;
        for(Map<String,Object>option:migrationOptions.getOrDefault(oldAnswerId,List.of())){
          List<Long>ids=db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,qid,option.get("label"));
          if(!ids.isEmpty()){
            int rank=fallbackRank;
            if("RANKING".equals(newType)&&option.get("rank_no") instanceof Number number)rank=number.intValue();
            db.update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",aid,ids.get(0),rank);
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
    db.update("INSERT INTO submission_events(submission_id,event_type,actor_id) VALUES(?,'EDITED',?)",submissionId,uid);
  }

  private String migrationKey(Map<String,Object> question) {
    String externalId=Objects.toString(question.get("externalId"),"").trim();
    if(!externalId.isEmpty())return "external:"+externalId;
    return "fingerprint:"+Objects.toString(question.get("sectionCode"),"").trim()+"|"
      +Objects.toString(question.get("dimensionName"),"").trim()+"|"
      +Objects.toString(question.get("text"),"").trim()+"|"
      +Objects.toString(question.get("oldType")!=null?question.get("oldType"):question.get("type"),"").trim();
  }

  private Boolean mandatoryValue(Object value){
    return Boolean.TRUE.equals(value)||(value instanceof Number n&&n.intValue()!=0);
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
