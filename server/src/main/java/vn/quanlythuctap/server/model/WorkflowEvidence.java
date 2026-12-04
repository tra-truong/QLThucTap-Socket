package vn.quanlythuctap.server.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

import vn.quanlythuctap.api.BusinessException;

/** Immutable files are separate from user-controlled filenames; metadata belongs to the locked aggregate. */

public final class WorkflowEvidence {
    public record Asset(String id,String filename,String sha256,long size,String category,int version,long uploadedBy,String at){}
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Path ROOT=Path.of(System.getenv().getOrDefault("WORKFLOW_UPLOAD_DIR","data/workflow-files")).toAbsolutePath().normalize();
    private final WorkflowStore store;
    private final WorkflowProcessService process;
    public WorkflowEvidence(WorkflowStore store,WorkflowProcessService process){this.store=store;this.process=process;}
    public String key(long actor,String resource,long id)throws Exception{
        if(resource.equals("ho-so")){
            if(process.cases(actor).stream().noneMatch(c->c.dossier().id()==id))throw new BusinessException("Hồ sơ ngoài phạm vi.");
            return WorkflowPipeline.dossier(id);
        }
        if(!resource.equals("sinh-vien"))throw new BusinessException("Nguồn minh chứng không hợp lệ.");
        var account=store.activeActor(actor);
        var student=store.listStudents(0).stream().filter(s->s.studentId()==id).findFirst().orElseThrow(()->new BusinessException("Không tìm thấy sinh viên."));
        if(account.role().equals("SINH_VIEN")){if(student.accountId()!=actor)throw new BusinessException("Không phải hồ sơ của bạn.");}
        else {WorkflowFlow.role(account,"GIAO_VU","PHO_KHOA","TRUONG_KHOA","NHAN_VIEN_DAO_TAO","PHO_PHONG_DAO_TAO","NHAN_VIEN_CTSV","PHO_PHONG_CTSV","BAN_GIAM_HIEU");store.requireFacultyScope(actor,student.departmentId());}
        return WorkflowPipeline.student(id);
    }
    public Asset upload(long actor,String resource,long id,String filename,String category,byte[] bytes)throws Exception{
        String key=key(actor,resource,id);var account=store.activeActor(actor);
        if(Set.of("BAN_GIAM_HIEU","HANH_CHINH","PHO_KHOA","TRUONG_KHOA").contains(account.role()))throw new BusinessException("Vai trò xem/duyệt không được thay minh chứng của người lập.");
        if(bytes.length==0||bytes.length>20*1024*1024)throw new BusinessException("Tệp cần từ 1 byte đến 20 MB.");
        if(category==null||!Set.of("HOC_VU","CTSV","BAO_CAO","XAC_NHAN_DON_VI","BIEN_BAN","PHU_LUC","SAN_PHAM").contains(category))throw new BusinessException("Chọn loại minh chứng hợp lệ.");
        String name=filename==null?"minh-chung":filename.replace('\\','/');name=name.substring(name.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}]","");if(name.isBlank()||name.length()>200)throw new BusinessException("Tên tệp không hợp lệ.");
        Files.createDirectories(ROOT);String uuid=UUID.randomUUID().toString(),hash=hash(bytes);Path target=ROOT.resolve(uuid);Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
        String finalName=name;
        try {
            var state=store.pipeline().change(key,(c,old)->{
                if(resource.equals("ho-so"))WorkflowIntegrity.editable(old);
                int version=(int)old.values().keySet().stream().filter(k->k.startsWith("asset:")).count()+1;
                Asset asset=new Asset(uuid,finalName,hash,bytes.length,category,version,actor,LocalDateTime.now().toString());
                try{return old.transfer(account,"TAI_MINH_CHUNG",List.of(new WorkflowPipeline.Recipient(actor,account.fullName(),account.role(),account.facultyId(),account.internshipUnitId())),"Tệp "+finalName+" / v"+version,"asset:"+uuid,Map.of("asset:"+uuid,JSON.writeValueAsString(asset)));}
                catch(java.io.IOException e){throw new java.sql.SQLException("Không lưu được thông tin tệp.",e);}
            });
            return JSON.readValue(state.get("asset:"+uuid),Asset.class);
        }catch(Exception e){Files.deleteIfExists(target);throw e;}
    }
    public List<Asset> list(long actor,String resource,long id)throws Exception{
        var state=store.pipeline().read(key(actor,resource,id));var result=new ArrayList<Asset>();
        for(var entry:state.values().entrySet())if(entry.getKey().startsWith("asset:"))result.add(JSON.readValue(entry.getValue(),Asset.class));
        result.sort(Comparator.comparingInt(Asset::version));return List.copyOf(result);
    }
    public byte[] download(long actor,String resource,long id,String uuid)throws Exception{
        String key=key(actor,resource,id);var state=store.pipeline().read(key);require(store,null,key,"asset:"+uuid);return Files.readAllBytes(ROOT.resolve(uuid));
    }
    public static void require(WorkflowStore store,java.sql.Connection c,String key,String reference)throws java.sql.SQLException,BusinessException {
        if(reference==null||!reference.matches("asset:[0-9a-fA-F-]{36}"))throw new BusinessException("Cần tải tệp minh chứng và chọn phiên bản đã lưu.");
        var state=store.pipeline().read(c,key);String encoded=state.get(reference);
        if(encoded.isBlank())throw new BusinessException("Minh chứng không thuộc hồ sơ này.");
        try {var asset=JSON.readValue(encoded,Asset.class);byte[] data=Files.readAllBytes(ROOT.resolve(asset.id()));if(!hash(data).equals(asset.sha256()))throw new BusinessException("Tệp minh chứng bị thay đổi hoặc hỏng.");}
        catch(BusinessException e){throw e;}catch(Exception e){throw new BusinessException("Không đọc được tệp minh chứng đã lưu.");}
    }
    private static String hash(byte[] bytes)throws java.security.NoSuchAlgorithmException{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
