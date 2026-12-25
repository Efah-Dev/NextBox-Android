package libbox

// A list crosses to the app as an iterator: gomobile binds no slices but []byte.

type StringIterator interface {
	Len() int32
	HasNext() bool
	Next() string
}

// StringBox carries a string where the app expects an object.
type StringBox struct {
	Value string
}

type iterator[T any] struct {
	values []T
}

func newIterator[T any](values []T) *iterator[T] { return &iterator[T]{values} }

// newPtrIterator hands out pointers to copies: the app may keep them.
func newPtrIterator[T any](values []T) *iterator[*T] {
	out := make([]*T, len(values))
	for i := range values {
		v := values[i]
		out[i] = &v
	}
	return &iterator[*T]{out}
}

func (i *iterator[T]) Len() int32 { return int32(len(i.values)) }

func (i *iterator[T]) HasNext() bool { return len(i.values) > 0 }

func (i *iterator[T]) Next() T {
	if len(i.values) == 0 {
		var zero T
		return zero
	}
	next := i.values[0]
	i.values = i.values[1:]
	return next
}

type abstractIterator[T any] interface {
	Next() T
	HasNext() bool
}

// toSlice empties an iterator of the app's (nil: nothing).
func toSlice[T any](it abstractIterator[T]) []T {
	if it == nil {
		return nil
	}
	var values []T
	for it.HasNext() {
		values = append(values, it.Next())
	}
	return values
}

// strings is toSlice for the one iterator the app implements itself.
func stringsOf(it StringIterator) []string {
	if it == nil {
		return nil
	}
	return toSlice[string](it)
}
