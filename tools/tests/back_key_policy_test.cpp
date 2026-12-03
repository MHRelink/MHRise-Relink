#include "loader/rise_back_key_policy.h"
#include <cassert>

int main() {
    assert(rise_back_key::pass_to_android(true, 0, false));
    assert(!rise_back_key::pass_to_android(false, 0, false));
    assert(!rise_back_key::pass_to_android(true, 1, true));
    assert(!rise_back_key::pass_to_android(true, 0, true));
}
