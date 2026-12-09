package filters_test

import data.filters
import future.keywords.if

test_internal_viewer_sees_internal_row if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": true, "can_view_external_users": false, "firm_id": null},
        "row": {"user_type": "INTERNAL", "firm_id": null, "multi_firm_user": false},
    }
}

test_internal_viewer_without_internal_permission_is_denied if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": false, "firm_id": null},
        "row": {"user_type": "INTERNAL", "firm_id": null, "multi_firm_user": false},
    }
}

test_external_viewer_sees_own_firm_row if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": false},
    }
}

test_external_viewer_cannot_see_other_firm_row if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "22222222-2222-2222-2222-222222222222", "multi_firm_user": false},
    }
}

test_external_viewer_sees_single_firm_user_with_inactive_profile if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": false, "active_profile": false},
    }
}

test_external_viewer_sees_multi_firm_user_in_own_firm if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true, "active_profile": true},
    }
}

test_external_viewer_cannot_see_multi_firm_user_with_inactive_profile_in_own_firm if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true, "active_profile": false},
    }
}

test_external_viewer_cannot_see_multi_firm_user_without_active_profile_fact if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true},
    }
}

test_external_viewer_cannot_see_multi_firm_user_in_other_firm if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "22222222-2222-2222-2222-222222222222", "multi_firm_user": true, "active_profile": true},
    }
}

test_external_viewer_cannot_see_internal_user_in_own_firm if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": true, "can_view_external_users": true, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "INTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true, "active_profile": true},
    }
}

test_external_viewer_without_firm_cannot_see_row_without_firm if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": null},
        "row": {"user_type": "EXTERNAL", "firm_id": null, "multi_firm_user": false},
    }
}

test_external_viewer_without_permission_cannot_see_own_firm if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": false, "actor_external": true, "can_view_internal_users": false, "can_view_external_users": false, "firm_id": "11111111-1111-1111-1111-111111111111"},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true, "active_profile": true},
    }
}

test_internal_viewer_with_external_permission_cannot_see_multi_firm_internal_row if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": null},
        "row": {"user_type": "INTERNAL", "firm_id": null, "multi_firm_user": true},
    }
}

test_internal_viewer_with_internal_permission_cannot_see_external_row if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": true, "can_view_external_users": false, "firm_id": null},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true},
    }
}

test_internal_viewer_with_external_permission_sees_multi_firm_row if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": null},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": true},
    }
}

test_internal_viewer_with_external_permission_does_not_see_profile_less_row if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": null},
        "row": {"user_type": null, "firm_id": null, "multi_firm_user": false},
    }
}

test_internal_viewer_with_external_permission_sees_external_row if {
    filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": true, "firm_id": null},
        "row": {"user_type": "EXTERNAL", "firm_id": "11111111-1111-1111-1111-111111111111", "multi_firm_user": false},
    }
}

test_actor_with_no_permissions_sees_nothing if {
    not filters.user_search_include with input as {
        "actor": {"actor_internal": true, "actor_external": false, "can_view_internal_users": false, "can_view_external_users": false, "firm_id": null},
        "row": {"user_type": "INTERNAL", "firm_id": null, "multi_firm_user": false},
    }
}
