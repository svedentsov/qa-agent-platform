const isIntrinsicElement = (name) => (
  name.type === 'JSXIdentifier'
  && (name.name === name.name.toLowerCase() || name.name.includes('-'))
);

const attributeExpression = (types, attribute) => {
  if (!attribute?.value) return types.booleanLiteral(true);
  if (types.isStringLiteral(attribute.value)) return attribute.value;
  if (
    types.isJSXExpressionContainer(attribute.value)
    && !types.isJSXEmptyExpression(attribute.value.expression)
  ) {
    return attribute.value.expression;
  }
  return null;
};

export default function cspStyleAttributePlugin({ types }) {
  return {
    name: 'qa-csp-style-attribute',
    visitor: {
      Program: {
        enter(path, state) {
          state.cspStyleHelper = null;
        },
        exit(path, state) {
          if (!state.cspStyleHelper) return;
          path.unshiftContainer(
            'body',
            types.importDeclaration(
              [
                types.importSpecifier(
                  types.cloneNode(state.cspStyleHelper),
                  types.identifier('cspClassName'),
                ),
              ],
              types.stringLiteral('@/security/cspDynamicStyles'),
            ),
          );
        },
      },
      JSXOpeningElement(path, state) {
        if (!isIntrinsicElement(path.node.name)) return;

        const attributes = path.node.attributes;
        const styleIndex = attributes.findIndex(
          (attribute) => (
            types.isJSXAttribute(attribute)
            && types.isJSXIdentifier(attribute.name, { name: 'style' })
          ),
        );
        if (styleIndex < 0) return;

        const styleAttribute = attributes[styleIndex];
        const styleExpression = attributeExpression(types, styleAttribute);
        if (!styleExpression) return;

        if (!state.cspStyleHelper) {
          state.cspStyleHelper = path.scope.getProgramParent().generateUidIdentifier('cspClassName');
        }

        const classIndex = attributes.findIndex(
          (attribute) => (
            types.isJSXAttribute(attribute)
            && types.isJSXIdentifier(attribute.name, { name: 'className' })
          ),
        );
        const existingClass = classIndex >= 0
          ? attributeExpression(types, attributes[classIndex])
          : null;
        const call = types.callExpression(
          types.cloneNode(state.cspStyleHelper),
          existingClass ? [styleExpression, existingClass] : [styleExpression],
        );
        const classAttribute = types.jsxAttribute(
          types.jsxIdentifier('className'),
          types.jsxExpressionContainer(call),
        );

        if (classIndex >= 0) {
          attributes[classIndex] = classAttribute;
          attributes.splice(styleIndex, 1);
        } else {
          attributes[styleIndex] = classAttribute;
        }
      },
    },
  };
}
