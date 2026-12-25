package com.narvalo.photoservice.dto.response;

/** Someone added to an album with a personal link: the album as shared now, and the link to send them. */
public record AlbumGuestDto(AlbumDto album, SignInLinkDto link) { }
