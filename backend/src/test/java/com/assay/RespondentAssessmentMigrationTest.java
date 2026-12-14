package com.assay;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RespondentAssessmentMigrationTest {
  private static final String NEW_QUESTIONS="SELECT q.id,q.external_id AS externalId,q.section_id AS sectionId,q.dimension_id AS dimensionId,q.question_text AS text,q.question_type AS type,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName FROM questions q JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id WHERE q.version_id=? ORDER BY s.sort_order,q.sort_order";
  private static final String OLD_ANSWERS="SELECT a.*,q.id AS oldQuestionId,q.external_id AS externalId,q.section_id AS oldSectionId,q.dimension_id AS oldDimensionId,q.question_text AS text,q.question_type AS oldType,q.help_text AS helpText,q.mandatory,q.validation_json AS validation,q.config_json AS config,s.code AS sectionCode,d.name AS dimensionName,o.label AS selectedLabel FROM answers a JOIN questions q ON q.id=a.question_id JOIN sections s ON s.id=q.section_id JOIN dimensions d ON d.id=q.dimension_id LEFT JOIN question_options o ON o.id=a.selected_option_id WHERE a.submission_id=?";
  private static final String OPTIONS="SELECT label,score,is_na FROM question_options WHERE question_id=? ORDER BY sort_order";

  @Mock JdbcTemplate db;
  @InjectMocks RespondentAssessmentService service;

  private JwtAuthenticationToken respondent(){
    Jwt jwt=Jwt.withTokenValue("token").header("alg","none").subject("42").claim("email","person@example.com").build();
    return new JwtAuthenticationToken(jwt);
  }

  private Map<String,Object> question(long id,String externalId,String text,String type){
    Map<String,Object> q=new LinkedHashMap<>();
    q.put("id",id);q.put("externalId",externalId);q.put("text",text);q.put("type",type);q.put("oldType",type);
    q.put("helpText","");q.put("mandatory",0);q.put("validation","{}");q.put("config","{}");
    q.put("sectionCode","A");q.put("dimensionName","Profile");q.put("oldQuestionId",id-100);
    return q;
  }

  private Map<String,Object> oldAnswer(Map<String,Object> oldQ){
    Map<String,Object> a=new LinkedHashMap<>(oldQ);a.put("id",501L);a.put("state","ANSWERED");a.put("value_text","Existing answer");return a;
  }

  private void stubAssigned(Map<String,Object> oldQ,Map<String,Object> newQ,List<Map<String,Object>> oldOptions,List<Map<String,Object>> newOptions,List<Map<String,Object>> answers){
    when(db.queryForList(contains("WHERE f.id=? AND fa.email=?"),org.mockito.ArgumentMatchers.eq(10L),org.mockito.ArgumentMatchers.eq("person@example.com"))).thenReturn(List.of(Map.of("id",10L,"storedStatus","PUBLISHED","linkStatus","ACTIVE","versionId",4L)));
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?",10L,42L)).thenReturn(List.of(Map.of("id",99L,"status","DRAFT","versionId",3L)));
    when(db.queryForMap("SELECT settings_json FROM form_versions WHERE id=?",4L)).thenReturn(Map.of("settings_json","{}"));
    when(db.queryForList(NEW_QUESTIONS,4L)).thenReturn(newQ==null?List.of():List.of(newQ));
    when(db.queryForList(OLD_ANSWERS,99L)).thenReturn(answers);
    long oldId=((Number)oldQ.get("oldQuestionId")).longValue();long newId=newQ==null?400L:((Number)newQ.get("id")).longValue();
    when(db.queryForList(OPTIONS,oldId)).thenReturn(oldOptions);when(db.queryForList(OPTIONS,newId)).thenReturn(newOptions);
    lenient().when(db.update(any(PreparedStatementCreator.class),any(KeyHolder.class))).thenAnswer(i->{KeyHolder h=i.getArgument(1);h.getKeyList().add(Map.of("GENERATED_KEY",502L));return 1;});
  }

  @Test void unchangedTextQuestionPreservesAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Same text","SHORT");Map<String,Object> newQ=question(400,"Q01","Same text","SHORT");
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));
    assertEquals(99L,service.startAssigned(10L,respondent()).get("submissionId"));
    verify(db).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void editedTextClearsAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Old text","SHORT");Map<String,Object> newQ=question(400,"Q01","New text","SHORT");
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));
    service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void changedTypeClearsAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Same","SHORT");Map<String,Object> newQ=question(400,"Q01","Same","LONG");
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void changedMandatoryClearsAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Same","SHORT");oldQ.put("mandatory",0);Map<String,Object> newQ=question(400,"Q01","Same","SHORT");newQ.put("mandatory",1);
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void changedValidationOrConfigClearsAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Same","SHORT");oldQ.put("validation","{\"maxLength\":20}");Map<String,Object> newQ=question(400,"Q01","Same","SHORT");newQ.put("validation","{\"maxLength\":40}");
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void changedOptionsClearAnswer(){
    Map<String,Object> oldQ=question(300,"Q01","Same","SINGLE");Map<String,Object> newQ=question(400,"Q01","Same","SINGLE");
    List<Map<String,Object>> oldOptions=List.of(Map.of("label","Yes","score",1,"is_na",false));List<Map<String,Object>> newOptions=List.of(Map.of("label","No","score",1,"is_na",false));
    Map<String,Object> answer=oldAnswer(oldQ);answer.put("selected_option_id",301L);answer.put("selectedLabel","Yes");
    stubAssigned(oldQ,newQ,oldOptions,newOptions,List.of(answer));service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void removedAndNewQuestionsCreateNoAnswer(){
    Map<String,Object> oldQ=question(300,"OLD","Removed","SHORT");stubAssigned(oldQ,null,List.of(),List.of(),List.of(oldAnswer(oldQ)));service.startAssigned(10L,respondent());
    verify(db,never()).update(any(PreparedStatementCreator.class),any(KeyHolder.class));
  }

  @Test void manualQuestionPreservesOnlyWhenFullyUnchanged(){
    Map<String,Object> oldQ=question(300,"","Architecture","SHORT");Map<String,Object> newQ=question(400,"","Architecture","SHORT");
    stubAssigned(oldQ,newQ,List.of(),List.of(),List.of(oldAnswer(oldQ)));assertEquals(99L,service.startAssigned(10L,respondent()).get("submissionId"));
  }

  @Test void unchangedMultiSelectionsPreserveLabels(){
    Map<String,Object> oldQ=question(300,"M01","Architecture","MULTI");Map<String,Object> newQ=question(400,"M01","Architecture","MULTI");
    List<Map<String,Object>> options=List.of(Map.of("label","Monolith","score",1,"is_na",false),Map.of("label","Hybrid","score",2,"is_na",false));
    Map<String,Object> answer=oldAnswer(oldQ);
    stubAssigned(oldQ,newQ,options,options,List.of(answer));
    when(db.queryForList("SELECT o.label,ao.rank_no FROM answer_options ao JOIN question_options o ON o.id=ao.option_id WHERE ao.answer_id=? ORDER BY ao.rank_no",501L)).thenReturn(List.of(Map.of("label","Monolith","rank_no",1),Map.of("label","Hybrid","rank_no",2)));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,400L,"Monolith")).thenReturn(List.of(700L));
    when(db.queryForList("SELECT id FROM question_options WHERE question_id=? AND label=? LIMIT 1",Long.class,400L,"Hybrid")).thenReturn(List.of(701L));
    service.startAssigned(10L,respondent());
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",502L,700L,1);
    verify(db).update("INSERT INTO answer_options(answer_id,option_id,rank_no) VALUES(?,?,?)",502L,701L,2);
  }

  @Test void publicLinkMigrationClearsChangedText(){
    FillController fill=new FillController(db);
    Map<String,Object> publicForm=new LinkedHashMap<>();publicForm.put("id",10L);publicForm.put("title","Form");publicForm.put("description","");publicForm.put("status","PUBLISHED");publicForm.put("vid",4L);publicForm.put("opens_at",Timestamp.valueOf("2020-01-01 00:00:00"));publicForm.put("expires_at",Timestamp.valueOf("2030-01-01 00:00:00"));
    when(db.queryForList("SELECT f.id,f.title,f.description,f.status,f.published_version_id AS vid,v.opens_at,v.expires_at FROM forms f JOIN form_versions v ON v.id=f.published_version_id WHERE f.share_token=? AND f.link_status='ACTIVE' AND f.deleted_at IS NULL","token")).thenReturn(List.of(publicForm));
    when(db.queryForObject("SELECT COUNT(*) FROM form_assignments WHERE form_id=?",Integer.class,10L)).thenReturn(0);
    when(db.queryForList("SELECT id,status,version_id AS versionId FROM submissions WHERE form_id=? AND user_id=?",10L,42L)).thenReturn(List.of(Map.of("id",99L,"status","DRAFT","versionId",3L)));
    when(db.queryForList(NEW_QUESTIONS,4L)).thenReturn(List.of(Map.of("id",400L,"externalId","Q01","text","New text","type","SHORT","helpText","","mandatory",0,"validation","{}","config","{}","sectionCode","A","dimensionName","Profile")));
    Map<String,Object> old=question(300,"Q01","Old text","SHORT");when(db.queryForList(OLD_ANSWERS,99L)).thenReturn(List.of(oldAnswer(old)));
    when(db.queryForList(OPTIONS,300L)).thenReturn(List.of());when(db.queryForList(OPTIONS,400L)).thenReturn(List.of());
    lenient().when(db.update(any(PreparedStatementCreator.class),any(KeyHolder.class))).thenAnswer(i->{KeyHolder h=i.getArgument(1);h.getKeyList().add(Map.of("GENERATED_KEY",502L));return 1;});
    Map<String,Object> result=fill.start("token",respondent());
    assertEquals(99L,result.get("submissionId"));
  }
}
