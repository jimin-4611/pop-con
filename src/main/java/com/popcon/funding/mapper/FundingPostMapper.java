package com.popcon.funding.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.funding.dto.FundingDtos.PostView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** [F] 펀딩 소식(NOTICE)·응원 댓글(COMMENT) */
@Mapper
public interface FundingPostMapper {

    /** memberId는 mine 표시용. 비회원이면 null */
    List<PostView> findVisible(@Param("fundingId") long fundingId, @Param("postType") String postType,
                               @Param("memberId") Long memberId, @Param("page") PageRequest page);

    long countVisible(@Param("fundingId") long fundingId, @Param("postType") String postType);

    int insert(@Param("fundingId") long fundingId, @Param("authorMemberId") long authorMemberId,
               @Param("postType") String postType, @Param("content") String content);

    /** 작성자 본인 글만 지운다 (DELETED) */
    int deleteOwn(@Param("postId") long postId, @Param("memberId") long memberId);
}
