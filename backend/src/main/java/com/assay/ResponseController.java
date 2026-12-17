package com.assay;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/forms/{fid}")
class ResponseController {
  final JdbcTemplate db;
  ResponseController(JdbcTemplate db) { this.db = db; }

  @GetMapping("/responses")
  Map<String, Object> responses(@PathVariable long fid, Authentication a) {
    Util.ownIncludingArchived(db, fid, a);
    long current=currentVersion(fid);
    List<Map<String, Object>> list = db.queryForList(
      "SELECT s.id AS submissionId,s.version_id AS versionId,u.id AS userId,u.name,u.email,s.status,s.submitted_at AS submittedAt,s.last_saved_at AS lastSavedAt,v.version_no AS versionNo,"
      + "CASE WHEN s.status='DRAFT' AND v.expires_at<=? THEN 'INCOMPLETE' ELSE s.status END AS displayStatus,"
      + "(SELECT COUNT(*) FROM answers a WHERE a.submission_id=s.id AND " + Util.HAS + ") AS answeredCount,"
      + "(SELECT COUNT(*) FROM questions q WHERE q.version_id=s.version_id) AS totalCount,"
      + "(SELECT ROUND(AVG(CASE WHEN q.question_type='SCALE' THEN a.value_number ELSE o.score END),2) FROM answers a JOIN questions q ON q.id=a.question_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=s.id AND s.status='SUBMITTED' AND ((q.question_type='SCALE' AND a.value_number IS NOT NULL) OR (o.score IS NOT NULL AND o.is_na=0))) AS score "
      + "FROM submissions s JOIN users u ON u.id=s.user_id JOIN form_versions v ON v.id=s.version_id WHERE s.form_id=? ORDER BY s.last_saved_at DESC", Timestamp.from(Instant.now()), fid);
    for (Map<String, Object> m : list) {
      long d = ((Number) m.get("answeredCount")).longValue(), t = ((Number) m.get("totalCount")).longValue();
      m.put("progressPct", t == 0 ? 0 : Math.round(d * 100.0 / t));
      m.put("isAssigned", false);
    }

    Set<String> submissionEmails = list.stream()
      .map(m -> Objects.toString(m.get("email"), "").toLowerCase())
      .filter(email -> !email.isEmpty())
      .collect(Collectors.toSet());

    List<Map<String, Object>> assignments = db.queryForList(
      "SELECT fa.email,u.id AS userId,u.name FROM form_assignments fa "
      + "LEFT JOIN users u ON u.email_normalized=fa.email AND u.role='RESPONDENT' "
      + "WHERE fa.form_id=? ORDER BY fa.email", fid);

    Map<String, Object> cv = db.queryForMap("SELECT id,version_no AS versionNo FROM form_versions WHERE id=?", current);
    int tqForCurrent = db.queryForObject("SELECT COUNT(*) FROM questions WHERE version_id=?", Integer.class, current);

    for (Map<String, Object> m : list) {
      String email = Objects.toString(m.get("email"), "").toLowerCase();
      if (!email.isEmpty() && assignments.stream().anyMatch(assignment -> email.equals(Objects.toString(assignment.get("email"), "").toLowerCase()))) {
        m.put("isAssigned", true);
      }
    }

    for (Map<String, Object> assignment : assignments) {
      String email = Objects.toString(assignment.get("email"), "").trim().toLowerCase();
      if (submissionEmails.contains(email)) continue;
      Map<String, Object> notStarted = new LinkedHashMap<>();
      notStarted.put("submissionId", null);
      notStarted.put("versionId", cv.get("id"));
      notStarted.put("userId", assignment.get("userId"));
      notStarted.put("name", assignment.get("name") == null ? email : assignment.get("name"));
      notStarted.put("email", email);
      notStarted.put("versionNo", cv.get("versionNo"));
      notStarted.put("status", "NOT_STARTED");
      notStarted.put("displayStatus", "NOT_STARTED");
      notStarted.put("answeredCount", 0);
      notStarted.put("totalCount", tqForCurrent);
      notStarted.put("progressPct", 0);
      notStarted.put("score", null);
      notStarted.put("submittedAt", null);
      notStarted.put("lastSavedAt", null);
      notStarted.put("isAssigned", true);
      list.add(notStarted);
    }
    Map<String, Object> f = db.queryForMap("SELECT f.id,f.title,COALESCE(pv.version_no,dv.version_no,1) AS versionNo,COALESCE(f.published_version_id,(SELECT MAX(v.id) FROM form_versions v WHERE v.form_id=f.id)) AS versionId FROM forms f LEFT JOIN form_versions pv ON pv.id=f.published_version_id LEFT JOIN form_versions dv ON dv.form_id=f.id AND dv.status='DRAFT' WHERE f.id=?", fid);
    long vid=current;f.remove("versionId");
    int tq=db.queryForObject("SELECT COUNT(*) FROM questions WHERE version_id=?",Integer.class,vid),sq=db.queryForObject("SELECT COUNT(*) FROM questions q WHERE q.version_id=? AND (q.question_type='SCALE' OR EXISTS(SELECT 1 FROM question_options o WHERE o.question_id=q.id AND o.score IS NOT NULL AND o.is_na=0))",Integer.class,vid);
    Map<String,Object> result=new LinkedHashMap<>();result.put("form",f);result.put("currentVersionId",current);result.put("versions",db.queryForList("SELECT id,version_no AS versionNo,status,published_at AS publishedAt FROM form_versions WHERE form_id=? ORDER BY version_no DESC",fid));result.put("totalQuestions",tq);result.put("scoredQuestions",sq);result.put("respondents",list);return result;
  }

  @GetMapping("/submissions/{sid}")
  Map<String, Object> detail(@PathVariable long fid, @PathVariable long sid, Authentication a) {
    Util.ownIncludingArchived(db, fid, a);
    List<Map<String, Object>> sr = db.queryForList("SELECT s.id,s.version_id AS versionId,u.name,u.email,s.status,s.submitted_at AS submittedAt,s.last_saved_at AS lastSavedAt,v.version_no AS versionNo FROM submissions s JOIN users u ON u.id=s.user_id JOIN form_versions v ON v.id=s.version_id WHERE s.id=? AND s.form_id=? AND s.status='SUBMITTED'", sid, fid);
    if (sr.isEmpty()) throw Util.err(404, "Not found");
    Map<String, Object> sub = sr.get(0);
    List<Map<String, Object>> rows = db.queryForList(
      "SELECT q.id,q.external_id AS externalId,sec.id AS sectionId,sec.code AS sectionCode,sec.name AS sectionName,d.name AS dimensionName,q.question_text AS text,q.question_type AS type,"
      + "a.id AS answerId,a.value_text AS answerValueText,a.value_number AS answerValueNumber,a.value_date AS answerValueDate,o.label AS optionLabel,CASE WHEN q.question_type='SCALE' THEN a.value_number ELSE o.score END AS score,a.remarks,a.state "
      + "FROM questions q JOIN sections sec ON sec.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id "
      + "LEFT JOIN answers a ON a.question_id=q.id AND a.submission_id=? LEFT JOIN question_options o ON o.id=a.selected_option_id "
      + "WHERE q.version_id=? ORDER BY sec.sort_order,q.sort_order", sid, sub.get("versionId"));
    Map<Object, Map<String, Object>> secs = new LinkedHashMap<>();
    int answered = 0; double sum = 0; int scored = 0;
    for (Map<String, Object> r : rows) {
      Map<String, Object> sec = secs.computeIfAbsent(r.get("sectionId"), k -> new LinkedHashMap<>(Map.of("id", r.get("sectionId"), "code", String.valueOf(r.get("sectionCode")), "name", r.get("sectionName"), "questions", new ArrayList<Map<String, Object>>())));
      @SuppressWarnings("unchecked") List<Map<String, Object>> ql = (List<Map<String, Object>>) sec.get("questions");
      ql.add(r);
      String answerText=detailAnswer(r);r.put("answerText",answerText);r.remove("answerId");r.remove("answerValueText");r.remove("answerValueNumber");r.remove("answerValueDate");r.remove("optionLabel");if (answerText != null) answered++;
      if (r.get("score") != null) { sum += ((Number) r.get("score")).doubleValue(); scored++; }
    }
    sub.put("answeredCount", answered); sub.put("totalCount", rows.size()); sub.put("score", scored == 0 ? null : Math.round(sum / scored * 100) / 100.0);
    return Map.of("submission", sub, "sections", new ArrayList<>(secs.values()));
  }

  @GetMapping("/questions/summary") List<Map<String,Object>> summary(@PathVariable long fid,@RequestParam(required=false) String sectionId,@RequestParam(required=false) Long versionId,Authentication a){
    Util.ownIncludingArchived(db,fid,a);long vid=selectedVersion(fid,versionId);String base="SELECT q.id AS questionId,q.external_id AS externalId,s.id AS sectionId,s.code AS sectionCode,s.name AS sectionName,d.name AS dimensionName,q.question_text AS text,q.question_type AS type,q.config_json AS config FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=?";List<Map<String,Object>> qs;
    if(sectionId==null||sectionId.isBlank())qs=db.queryForList(base+" ORDER BY s.sort_order,q.sort_order",vid);else{try{qs=db.queryForList(base+" AND s.id=? ORDER BY s.sort_order,q.sort_order",vid,Long.parseLong(sectionId));}catch(NumberFormatException ex){qs=db.queryForList(base+" AND s.code=? ORDER BY s.sort_order,q.sort_order",vid,sectionId);}}List<Map<String,Object>> out=new ArrayList<>();
    for(Map<String,Object> q:qs){long qid=((Number)q.get("questionId")).longValue();String questionType=(String)q.get("type");List<Map<String,Object>> as=db.queryForList("SELECT a.id,a.selected_option_id,a.value_text,a.value_number,a.value_date,o.label,o.score,o.is_na FROM answers a JOIN submissions s ON s.id=a.submission_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE s.form_id=? AND s.version_id=? AND s.status='SUBMITTED' AND a.question_id=? AND (a.selected_option_id IS NOT NULL OR a.value_text IS NOT NULL OR a.value_number IS NOT NULL OR a.value_date IS NOT NULL OR EXISTS(SELECT 1 FROM answer_options ao WHERE ao.answer_id=a.id))",fid,vid,qid);Map<String,Integer> counts=new LinkedHashMap<>();double sum=0;int scored=0;Map<String,Object> config=Util.jsonMap(q.get("config"));Map<String,Object> scaleLabels=config==null?null:Util.jsonMap(config.get("labels"));if(scaleLabels==null)scaleLabels=Map.of();List<?> specialOptions=config!=null&&config.get("specialOptions") instanceof List<?> list?list:List.of();for(Map<String,Object>x:as){if(x.get("selected_option_id")!=null){String label=Objects.toString(x.get("label"),"");counts.merge(label,1,Integer::sum);if(x.get("score")!=null&&!Boolean.TRUE.equals(x.get("is_na"))){sum+=((Number)x.get("score")).doubleValue();scored++;}}else if(x.get("value_number")!=null){String numeric=new BigDecimal(x.get("value_number").toString()).stripTrailingZeros().toPlainString();counts.merge(Objects.toString(scaleLabels.get(numeric),numeric),1,Integer::sum);if("SCALE".equals(questionType)){sum+=((Number)x.get("value_number")).doubleValue();scored++;}}else if(x.get("value_text")!=null){String value=Objects.toString(x.get("value_text"),"");String label=specialOptions.stream().filter(Map.class::isInstance).map(Map.class::cast).filter(option->value.equals(option.get("value"))).map(option->Objects.toString(option.get("label"),value)).findFirst().orElse(value.equals("DONT_KNOW")?"Don't know":value.equals("NOT_APPLICABLE")?"N/A":value);counts.merge(label,1,Integer::sum);}}
      String type=(String)q.get("type");boolean textType=List.of("SHORT","LONG","EMAIL","NUMBER","DATE","TIME").contains(type);List<Map<String,Object>> dist=textType?null:counts.entrySet().stream().map(e->Map.<String,Object>of("label",e.getKey(),"count",e.getValue(),"pct",as.isEmpty()?0:Math.round(e.getValue()*10000.0/as.size())/100.0)).toList();q.put("answeredCount",as.size());q.put("distribution",dist);q.put("avgScore",scored==0?null:Math.round(sum*100.0/scored)/100.0);out.add(q);
    }return out;
  }

  @GetMapping("/questions/{qid}/answers") List<Map<String,Object>> questionAnswers(@PathVariable long fid,@PathVariable long qid,@RequestParam(required=false) Long versionId,Authentication a){
    Util.ownIncludingArchived(db,fid,a);long vid=selectedVersion(fid,versionId);List<Map<String,Object>> qs=db.queryForList("SELECT id,question_type,config_json AS config FROM questions WHERE id=? AND version_id=?",qid,vid);if(qs.isEmpty())throw Util.err(404,"Question not found");String type=(String)qs.get(0).get("question_type");Map<String,Object> config=Util.jsonMap(qs.get(0).get("config"));List<Map<String,Object>> subs=db.queryForList("SELECT s.id AS submissionId,u.name,u.email,s.status FROM submissions s JOIN users u ON u.id=s.user_id WHERE s.form_id=? AND s.version_id=? AND s.status='SUBMITTED' ORDER BY u.name",fid,vid);List<Map<String,Object>> out=new ArrayList<>();
    for(Map<String,Object> sub:subs){long sid=((Number)sub.get("submissionId")).longValue();List<Map<String,Object>> aa=db.queryForList("SELECT id,selected_option_id,value_text,value_number,value_date,remarks FROM answers WHERE submission_id=? AND question_id=?",sid,qid);Map<String,Object> row=new LinkedHashMap<>(sub);boolean answered=!aa.isEmpty()&&hasValue(aa.get(0));row.put("answerText",answered?answerText(aa.get(0),type,config):null);row.put("score",answered?score(aa.get(0),type):null);row.put("remarks",aa.isEmpty()?null:aa.get(0).get("remarks"));out.add(row);}return out;
  }

  @GetMapping("/scores") Map<String,Object> scores(@PathVariable long fid,@RequestParam(required=false) Long versionId,Authentication a){
    Util.ownIncludingArchived(db,fid,a);long vid=selectedVersion(fid,versionId);Map<String,Object> ver=db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?",vid);double target=3.0;try{Object val=new com.fasterxml.jackson.databind.ObjectMapper().readValue(String.valueOf(ver.get("settings_json")),Map.class).get("target");if(val instanceof Number n)target=n.doubleValue();}catch(Exception ignored){}
    List<Map<String,Object>> qs=db.queryForList("SELECT q.id AS questionId,q.external_id AS externalId,q.section_id AS sectionId,s.code,s.name AS sectionName,q.dimension_id AS dimensionId,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,d.sort_order,q.sort_order",vid);Map<Long,List<Double>> byQ=new HashMap<>(),byDim=new HashMap<>(),bySec=new HashMap<>();
    for(Map<String,Object>q:qs){long qid=((Number)q.get("questionId")).longValue(),did=((Number)q.get("dimensionId")).longValue(),sid=((Number)q.get("sectionId")).longValue();List<Map<String,Object>> vals=db.queryForList("SELECT CASE WHEN q.question_type='SCALE' THEN a.value_number ELSE o.score END AS score FROM answers a JOIN questions q ON q.id=a.question_id JOIN submissions sub ON sub.id=a.submission_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE sub.form_id=? AND sub.version_id=? AND sub.status='SUBMITTED' AND a.question_id=? AND ((q.question_type='SCALE' AND a.value_number IS NOT NULL) OR (o.score IS NOT NULL AND o.is_na=0))",fid,vid,qid);for(Map<String,Object>x:vals){double n=((Number)x.get("score")).doubleValue();byQ.computeIfAbsent(qid,k->new ArrayList<>()).add(n);byDim.computeIfAbsent(did,k->new ArrayList<>()).add(n);bySec.computeIfAbsent(sid,k->new ArrayList<>()).add(n);}}
    List<Map<String,Object>> sections=new ArrayList<>();Set<Long> seen=new HashSet<>();for(Map<String,Object>q:qs){long sid=((Number)q.get("sectionId")).longValue();if(!seen.add(sid))continue;List<Map<String,Object>> dims=new ArrayList<>();Set<Long> sd=new HashSet<>();for(Map<String,Object>x:qs)if(((Number)x.get("sectionId")).longValue()==sid){long did=((Number)x.get("dimensionId")).longValue();if(sd.add(did)){Map<String,Object> dm=new LinkedHashMap<>();dm.put("id",did);dm.put("name",x.get("dimensionName"));dm.put("score",avg(byDim.get(did)));dm.put("scoredQuestions",(int)qs.stream().filter(t->((Number)t.get("dimensionId")).longValue()==did&&byQ.containsKey(((Number)t.get("questionId")).longValue())).count());dims.add(dm);}}Map<String,Object> sec=new LinkedHashMap<>();sec.put("id",sid);sec.put("code",q.get("code"));sec.put("name",q.get("sectionName"));sec.put("score",avg(bySec.get(sid)));sec.put("dimensions",dims);sections.add(sec);}
    List<Double> all=byQ.values().stream().flatMap(List::stream).toList();List<Map<String,Object>> heat=qs.stream().map(q->{Map<String,Object> h=new LinkedHashMap<>();h.put("questionId",q.get("questionId"));h.put("externalId",q.get("externalId"));h.put("sectionId",q.get("sectionId"));h.put("avgScore",avg(byQ.get(((Number)q.get("questionId")).longValue())));return h;}).toList();Map<String,Object> result=new LinkedHashMap<>();result.put("target",target);result.put("overall",avg(all));result.put("sections",sections);result.put("heat",heat);return result;
  }

  @GetMapping(value="/export",produces="text/csv; charset=UTF-8") ResponseEntity<byte[]> export(@PathVariable long fid,@RequestParam String format,@RequestParam(required=false) Long versionId,Authentication a){
    Util.ownIncludingArchived(db,fid,a);
    if(!List.of("wide","long").contains(format))throw Util.err(400,"Format must be wide or long");
    selectedVersion(fid,versionId);
    StringBuilder csv=new StringBuilder("\uFEFF");
    if(format.equals("wide")){
      List<Map<String,Object>> subs=db.queryForList(
        "SELECT s.id,s.version_id AS versionId,u.name,u.email,s.status,s.submitted_at FROM submissions s JOIN users u ON u.id=s.user_id "
        + "WHERE s.form_id=? AND s.status='SUBMITTED' ORDER BY s.last_saved_at",fid);
      List<Map<String,Object>> qs=db.queryForList(
        "SELECT q.id,q.external_id AS externalId,q.question_text AS text,q.question_type AS type,q.config_json AS config FROM questions q "
        + "JOIN form_versions v ON v.id=q.version_id WHERE v.form_id=? ORDER BY v.version_no DESC, q.sort_order",fid);
      LinkedHashMap<String,Map<String,Object>> orderedQuestions=new LinkedHashMap<>();
      for(Map<String,Object> q:qs){
        String key=Objects.toString(q.get("externalId"),"Q"+q.get("id"));
        orderedQuestions.putIfAbsent(key,q);
      }
      List<String> h=new ArrayList<>(List.of("Respondent","Email","Status","Progress %","Score","Submitted at"));
      h.addAll(orderedQuestions.keySet());
      line(csv,h);
      for(Map<String,Object>s:subs){
        long sid=((Number)s.get("id")).longValue();
        long submissionVersion=((Number)s.get("versionId")).longValue();
        List<Map<String,Object>> versionAnswers=db.queryForList(
          "SELECT q.external_id AS externalId,q.id AS questionId,q.question_type AS type,q.config_json AS config,a.id,a.selected_option_id,a.value_text,a.value_number,a.value_date "
          + "FROM questions q LEFT JOIN answers a ON a.question_id=q.id AND a.submission_id=? "
          + "WHERE q.version_id=?",sid,submissionVersion);
        Map<String,String> answersByKey=new LinkedHashMap<>();
        int answered=0;
        for(Map<String,Object>rowAnswer:versionAnswers){
          if(rowAnswer.get("id")!=null)answered++;
          String key=Objects.toString(rowAnswer.get("externalId"),"Q"+rowAnswer.get("questionId"));
          if(rowAnswer.get("id")!=null)answersByKey.put(key,answerText(rowAnswer,(String)rowAnswer.get("type"),Util.jsonMap(rowAnswer.get("config"))));
        }
        double progress=orderedQuestions.isEmpty()?0:Math.round(answered*10000.0/orderedQuestions.size())/100.0;
        Object score=db.queryForObject("SELECT AVG(CASE WHEN q.question_type='SCALE' THEN a.value_number ELSE o.score END) FROM answers a JOIN questions q ON q.id=a.question_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=? AND ((q.question_type='SCALE' AND a.value_number IS NOT NULL) OR (o.score IS NOT NULL AND o.is_na=0))",Object.class,sid);
        List<String> row=new ArrayList<>(List.of(str(s.get("name")),str(s.get("email")),str(s.get("status")),String.valueOf(progress),score==null?"":String.valueOf(Math.round(((Number)score).doubleValue()*100.0)/100.0),str(s.get("submitted_at"))));
        for(String key:orderedQuestions.keySet())row.add(answersByKey.getOrDefault(key,""));
        line(csv,row);
      }
    }
    else {
      List<Map<String,Object>> subs=db.queryForList("SELECT s.id,s.version_id AS versionId,u.name,u.email,s.status,s.submitted_at FROM submissions s JOIN users u ON u.id=s.user_id WHERE s.form_id=? AND s.status='SUBMITTED' ORDER BY s.last_saved_at",fid);
      line(csv,List.of("Respondent","Email","Status","Q_ID","Section","Dimension","Question","Type","Answer","Score","Comment","Submitted at"));
      for(Map<String,Object>s:subs){
        long sid=((Number)s.get("id")).longValue();
        long submissionVersion=((Number)s.get("versionId")).longValue();
        List<Map<String,Object>> versionQuestions=db.queryForList(
          "SELECT q.id,q.external_id AS externalId,q.question_text AS text,q.question_type AS type,q.config_json AS config,s.name AS section,d.name AS dimension "
          + "FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id "
          + "WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order", submissionVersion);
        for(Map<String,Object>q:versionQuestions){
          List<Map<String,Object>> ans=db.queryForList(
            "SELECT id,selected_option_id,value_text,value_number,value_date,remarks FROM answers WHERE submission_id=? AND question_id=?", sid,q.get("id"));
          if(ans.isEmpty()) continue;
          Map<String,Object>x=ans.get(0);
          line(csv,List.of(str(s.get("name")),str(s.get("email")),str(s.get("status")),Objects.toString(q.get("externalId"),"Q"+q.get("id")),str(q.get("section")),str(q.get("dimension")),str(q.get("text")),str(q.get("type")),answerText(x,(String)q.get("type"),Util.jsonMap(q.get("config"))),str(score(x,(String)q.get("type"))),str(x.get("remarks")),str(s.get("submitted_at"))));
        }
      }
    }
    String slug="form-"+fid;
    return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+slug+"-responses-"+format+".csv\"").contentType(MediaType.parseMediaType("text/csv; charset=UTF-8")).body(csv.toString().getBytes(StandardCharsets.UTF_8));
  }

  @GetMapping(value="/submissions/{sid}/export",produces="text/csv; charset=UTF-8") ResponseEntity<byte[]> exportPerson(@PathVariable long fid,@PathVariable long sid,Authentication a){
    Util.ownIncludingArchived(db,fid,a);List<Map<String,Object>> rows=db.queryForList("SELECT q.id,q.external_id AS externalId,q.question_text AS text,q.question_type AS type,q.config_json AS config,s.code,s.name AS section,d.name AS dimension FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id JOIN submissions sub ON sub.version_id=q.version_id WHERE sub.id=? AND sub.form_id=? AND sub.status='SUBMITTED' ORDER BY s.sort_order,q.sort_order",sid,fid);if(rows.isEmpty())throw Util.err(404,"Submission not found");StringBuilder csv=new StringBuilder("\uFEFF");line(csv,List.of("Q_ID","Section","Dimension","Question","Type","Answer","Score","Comment"));for(Map<String,Object>q:rows){List<Map<String,Object>>ans=db.queryForList("SELECT id,selected_option_id,value_text,value_number,value_date,remarks FROM answers WHERE submission_id=? AND question_id=?",sid,q.get("id"));Map<String,Object>x=ans.isEmpty()?Map.of():ans.get(0);line(csv,List.of(Objects.toString(q.get("externalId"),"Q"+q.get("id")),str(q.get("code"))+" "+str(q.get("section")),str(q.get("dimension")),str(q.get("text")),str(q.get("type")),ans.isEmpty()?"":answerText(x,(String)q.get("type"),Util.jsonMap(q.get("config"))),ans.isEmpty()?"":str(score(x,(String)q.get("type"))),ans.isEmpty()?"":str(x.get("remarks"))));}return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"respondent-"+sid+"-response.csv\"").contentType(MediaType.parseMediaType("text/csv; charset=UTF-8")).body(csv.toString().getBytes(StandardCharsets.UTF_8));
  }

  private long currentVersion(long fid){List<Long>x=db.queryForList("SELECT COALESCE(published_version_id,(SELECT MAX(id) FROM form_versions WHERE form_id=?)) FROM forms WHERE id=?",Long.class,fid,fid);if(x.isEmpty()||x.get(0)==null)throw Util.err(404,"Version not found");return x.get(0);}
  private long selectedVersion(long fid,Long requested){if(requested==null)return currentVersion(fid);if(db.queryForList("SELECT id FROM form_versions WHERE id=? AND form_id=?",requested,fid).isEmpty())throw Util.err(404,"Version not found");return requested;}
  private Object avg(List<Double>x){return x==null||x.isEmpty()?null:Math.round(x.stream().mapToDouble(Double::doubleValue).average().orElse(0)*100.0)/100.0;}
  String answerText(Map<String,Object>a,String type,Map<String,Object>config){if("SCALE".equals(type)&&a.get("value_number")!=null)return scaleAnswerText(a.get("value_number"),config);if(a.get("selected_option_id")!=null){List<String> labs=db.queryForList("SELECT label FROM question_options WHERE id=?",String.class,a.get("selected_option_id"));return labs.isEmpty()?"":labs.get(0);}long aid=a.get("id")==null?-1:((Number)a.get("id")).longValue();if(type.equals("MULTI")||type.equals("RANKING")){List<Map<String,Object>> os=db.queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",aid);List<String> v=new ArrayList<>();for(Map<String,Object>o:os)v.add(type.equals("RANKING")?o.get("rank_no")+". "+o.get("label"):str(o.get("label")));return String.join(" | ",v);}Object v=a.get("value_text");if(v==null)v=a.get("value_number");if(v==null)v=a.get("value_date");return specialLabel(v);}
  static String scaleAnswerText(Object value,Map<String,Object>config){String number;try{number=new BigDecimal(value.toString()).stripTrailingZeros().toPlainString();}catch(NumberFormatException ignored){number=Objects.toString(value,"");}Map<String,Object> labels=config==null?null:Util.jsonMap(config.get("labels"));Object label=labels==null?null:labels.get(number);return label==null?number:number+" - "+label;}
  private String detailAnswer(Map<String,Object> q){if(q.get("answerId")==null)return null;String type=(String)q.get("type");long aid=((Number)q.get("answerId")).longValue();if(type.equals("MULTI")||type.equals("RANKING")){List<Map<String,Object>> opts=db.queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",aid);List<String> values=new ArrayList<>();for(Map<String,Object>o:opts)values.add(type.equals("RANKING")?o.get("rank_no")+". "+o.get("label"):str(o.get("label")));return values.isEmpty()?null:String.join(" | ",values);}if(q.get("optionLabel")!=null)return str(q.get("optionLabel"));Object value=q.get("answerValueText");if(value==null)value=q.get("answerValueNumber");if(value==null)value=q.get("answerValueDate");return value==null?null:specialLabel(value);}
  private Object score(Map<String,Object>a,String type){if("SCALE".equals(type))return a.get("value_number");if(a.get("selected_option_id")==null)return null;List<BigDecimal>x=db.queryForList("SELECT score FROM question_options WHERE id=? AND is_na=0",BigDecimal.class,a.get("selected_option_id"));return x.isEmpty()?null:x.get(0);}
  private String specialLabel(Object value){if("DONT_KNOW".equals(value))return "Don't know";if("NOT_APPLICABLE".equals(value))return "N/A";return str(value);}
  private String str(Object v){return v==null?"":v.toString();}
  private boolean hasValue(Map<String,Object>a){if(a.get("selected_option_id")!=null||a.get("value_number")!=null||a.get("value_date")!=null||a.get("value_text")!=null&&!a.get("value_text").toString().isBlank())return true;long aid=((Number)a.get("id")).longValue();Integer n=db.queryForObject("SELECT COUNT(*) FROM answer_options WHERE answer_id=?",Integer.class,aid);return n!=null&&n>0;}
  private void line(StringBuilder b,List<String> values){b.append(values.stream().map(this::cell).collect(Collectors.joining(","))).append("\r\n");}
  private String cell(String value){String s=value==null?"":value;if(!s.isEmpty()&&"=+-@".indexOf(s.charAt(0))>=0)s="'"+s;return "\""+s.replace("\"","\"\"")+"\"";}
}
