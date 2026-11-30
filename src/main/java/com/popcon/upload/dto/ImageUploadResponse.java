package com.popcon.upload.dto;

/** [공통] 이미지 업로드 결과. url은 /uploads/images/... 로 시작하는 같은 사이트 경로 */
public record ImageUploadResponse(String url) {}
