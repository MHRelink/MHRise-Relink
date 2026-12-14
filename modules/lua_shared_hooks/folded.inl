// The compiler can fold several overloads of the same class onto one entry.
// Only expose pointers as typed objects/buffers if every signature agrees on that slot.
struct FoldedSignatures {
  struct Receiver {
    uint32_t owner;
    std::vector<Argument> args;
  };
  std::vector<Receiver> common;

  void add(uint32_t owner, const Layout &first, const Layout &other) {
    if (first.stack_bytes != other.stack_bytes || !(first.result == other.result))
      throw SharedLayoutConflict("Shared overloads have incompatible stack or return layouts");
    auto it = std::ranges::find(common, owner, &Receiver::owner);
    if (it == common.end()) {
      common.push_back({owner, first.args});
      it = std::prev(common.end());
    }
    std::erase_if(it->args, [&](const Argument &a) {
      return !contains(other.args, a);
    });
  }

  bool permits(uint32_t owner, const Argument &arg) const {
    auto it = std::ranges::find(common, owner, &Receiver::owner);
    return it == common.end() || contains(it->args, arg);
  }

  static bool contains(const std::vector<Argument> &args, const Argument &a) {
    return std::any_of(args.begin(), args.end(), [&](const Argument &b) {
      return a.location == b.location && a.offset == b.offset && a.type == b.type;
    });
  }
};
