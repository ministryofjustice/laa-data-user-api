package uk.gov.justice.laa.datauserapi.application.query.handler;

import org.junit.jupiter.api.Test;
import uk.gov.justice.laa.datauserapi.application.query.queryusersearch.SearchUsersQuery;
import uk.gov.justice.laa.datauserapi.application.query.service.UserSearchService;
import uk.gov.justice.laa.datauserapi.contracts.response.UserProfileQueryPage;
import uk.gov.justice.laa.datauserapi.dto.AuthenticatedEntraUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchUsersHandlerTest {

    @Test
    void delegatesQueryAndPreservesResult() {
        UserSearchService service = mock(UserSearchService.class);
        SearchUsersQuery query = new SearchUsersQuery(null);
        AuthenticatedEntraUser actor = mock(AuthenticatedEntraUser.class);
        UserProfileQueryPage expected = mock(UserProfileQueryPage.class);
        when(service.search(query, actor)).thenReturn(expected);

        assertThat(new SearchUsersHandler(service).handle(query, actor)).isSameAs(expected);
        verify(service).search(query, actor);
    }
}
