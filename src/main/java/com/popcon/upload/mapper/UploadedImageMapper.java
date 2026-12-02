package com.popcon.upload.mapper;

import com.popcon.upload.domain.UploadedImageData;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** [공통] 업로드 이미지(uploaded_image) 저장·조회. 공개 주소의 yyyy/MM/uuid.확장자 부분(file_key)으로 찾는다 */
@Mapper
public interface UploadedImageMapper {

    /** 이미지 파일 내용. 없으면 null */
    UploadedImageData findDataByFileKey(@Param("fileKey") String fileKey);

    boolean existsByFileKey(@Param("fileKey") String fileKey);

    /** 같은 file_key가 이미 있으면 넣지 않고 0을 돌려준다 */
    int insert(@Param("fileKey") String fileKey, @Param("contentType") String contentType,
               @Param("data") byte[] data, @Param("uploadedBy") Long uploadedBy);
}
