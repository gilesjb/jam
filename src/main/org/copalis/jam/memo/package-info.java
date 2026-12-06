/**
 * The core Jam classes used for memoization and build automation.
 * <p>
 * Cache invalidation is lazy: nothing is swept up front. Each cached entry is checked for staleness
 * when its method is called again.
 *
 * <h2>What gets cached</h2>
 * <ul>
 * <li>Calls to an interface's {@code default} methods go through a proxy and are keyed by an
 * {@link Invocation} made of the method name and parameters.
 * Varargs are flattened into the parameter list.
 * <li>Only methods that return something are cached. {@code void} methods are side-effecting,
 * so they always run.
 * </ul>
 *
 * <h2>How changes are detected</h2>
 * <ul>
 * <li>Anything that points at an external resource implements {@link Mutable},
 * which provides {@link Mutable#currentState()}.
 * <li>{@link Mutable#modifiedSince(java.io.Serializable)} is simply
 * {@code !Objects.equals(oldState, currentState())}.
 * A missing recorded state ({@code null}) therefore counts as modified.
 * <li>The {@link Memorizer} keeps a map from each {@code Mutable} to a snapshot of its state.
 * The map is keyed by object identity. A snapshot is taken the first time an object is seen as a parameter
 * or return value, and later sightings don't overwrite it.
 * <li>The state of {@link Mutable#CHANGED} never equals anything. It is recorded
 * as a dependency when a method declared to return a {@code Mutable} returns {@code null},
 * so anything that depends on that call is always treated as stale.
 * </ul>
 *
 * <h2>Dependency tracking</h2>
 * <ul>
 * <li>The memoizer keeps a stack of dependency sets, one per active call. A call's {@code Mutable}
 * parameters go into its own set, and a {@code Mutable} it returns goes into its caller's set.
 * When a call finishes, its set is merged into its caller's set.
 * Each {@link Result} therefore stores its transitive set of {@code Mutable} dependencies.
 * <li>A cache hit adds the cached result's dependencies and its {@code Mutable} return value to the caller's
 * set, so the chain survives memoized shortcuts.
 * <li>If a method has any parameter whose declared type isn't {@code Mutable},
 * its new dependency set starts as a copy of
 * the caller's current set rather than empty. A plain value, such as a {@code String} built from an earlier
 * file read, may have come from something the caller already read, so the method inherits everything
 * its caller has depended on so far.
 * </ul>
 *
 * <h2>Staleness checking</h2>
 * A cached result is stale ({@link Result#isCurrent(java.util.Map)} returns false)
 * if any of these is true:
 * <ol>
 * <li>Any {@code Mutable} parameter has changed since its recorded state.
 * <li>Any transitive dependency has changed.
 * <li>The return value is {@code Mutable} and has changed, for example because an output file
 * was deleted or edited.
 * </ol>
 * If the result is current, the cached value is returned (status {@link Observer.Status#CURRENT}).
 * If it is stale, the entry is removed and the method runs again (status {@link Observer.Status#REFRESH}).
 * Any cached calls the method makes are checked the same way, so only the stale parts of the call tree
 * actually run again.
 *
 * <h2>Saving and loading across runs</h2>
 * <ul>
 * <li>{@link Memorizer#save(java.io.OutputStream)} writes the recorded states and all
 * serializable results. Results with a non-serializable value or parameter are left out.
 * <li>{@link Memorizer#load(java.io.InputStream)} keeps only the states that are unchanged
 * when the cache is loaded. States for modified resources are dropped, so those resources read as
 * {@code null}, which counts as modified, and anything depending on them is stale.
 * <li>{@link Memorizer#forget()} clears everything explicitly.
 * </ul>
 *
 * @author gilesjb
 */
package org.copalis.jam.memo;
