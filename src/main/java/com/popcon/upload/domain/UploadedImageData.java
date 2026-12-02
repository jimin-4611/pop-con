package com.popcon.upload.domain;

/**
 * [공통] uploaded_image에서 읽은 이미지 파일 내용.
 * MyBatis는 메서드가 byte[]를 돌려주면 배열을 "여러 행"으로 보고 바꾸려다 실패해서, 한 칸짜리 객체로 감싸 받는다.
 */
public class UploadedImageData {
    private byte[] data;

    public byte[] getData() {
        return data;
    }

    public void setData(byte[] data) {
        this.data = data;
    }
}
